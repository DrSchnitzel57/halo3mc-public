"""Read Halo 3 Editing Kit tag files by Bungie's own field names.

Every kit tag carries its complete layout (names, types, block definitions), so nothing here is a
hand-written offset. A file is ``header | tag!{ blay{layout} bdat{data} } | want{...}``. Data mirrors
the layout: each block stores its raw elements first, then one ``tgst`` chunk per element holding a
sub-chunk for every field that owns out-of-line data (blocks, strings, references, resources).

Values come back as :class:`Struct` (``s["name"]``, nested blocks as lists). Blocks whose elements
are plain numbers can be large (vertices, indices); :meth:`Block.array` reads them with numpy.
"""
from __future__ import annotations

import struct
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Iterator

_U32 = struct.Struct("<I")
_CHUNK = struct.Struct("<4sII")


class TagError(RuntimeError):
    pass


@dataclass(frozen=True)
class Field:
    name: str
    type: str
    size: int
    offset: int
    index: int  # definition index for struct/block/array/enum/resource types
    owns_chunk: bool


@dataclass(frozen=True)
class StructDef:
    name: str
    size: int
    fields: tuple[Field, ...]
    by_name: dict[str, Field]


_SCALARS = {
    "char integer": "<b", "short integer": "<h", "long integer": "<i", "int64 integer": "<q",
    "byte integer": "<B", "word integer": "<H", "dword integer": "<I", "qword integer": "<Q",
    "angle": "<f", "real": "<f", "real fraction": "<f", "real slider": "<f",
    "char enum": "<b", "short enum": "<h", "enum": "<h", "long enum": "<i",
    "byte flags": "<B", "word flags": "<H", "long flags": "<I",
    "byte block flags": "<B", "word block flags": "<H", "long block flags": "<I",
    "char block index": "<b", "short block index": "<h", "long block index": "<i",
    "custom char block index": "<b", "custom short block index": "<h", "custom long block index": "<i",
    "tag": "<I", "point 2d": "<2h", "rectangle 2d": "<4h",
    "rgb color": "<I", "argb color": "<I",
    "real point 2d": "<2f", "real point 3d": "<3f", "real vector 2d": "<2f", "real vector 3d": "<3f",
    "real quaternion": "<4f", "real euler angles 2d": "<2f", "real euler angles 3d": "<3f",
    "real plane 2d": "<3f", "real plane 3d": "<4f", "real rgb color": "<3f", "real argb color": "<4f",
    "real hsv color": "<3f", "real ahsv color": "<4f",
    "short integer bounds": "<2h", "short bounds": "<2h", "angle bounds": "<2f", "real bounds": "<2f",
    "real fraction bounds": "<2f", "fraction bounds": "<2f",
}


def _fourcc(raw: bytes) -> str:
    return raw[::-1].decode("latin-1")


class Layout:
    """The self-description at the start of a tag."""

    def __init__(self, data: bytes, start: int, end: int, packed: bool = False) -> None:
        parts: dict[str, bytes] = self._packed(data, start, end) if packed else {}
        at = end if packed else start
        while at + 12 <= end:
            code, _version, size = _CHUNK.unpack_from(data, at)
            parts[_fourcc(code)] = data[at + 12:at + 12 + size]
            at += 12 + size
        self.parts = parts
        text = parts["str*"]

        def name(offset: int) -> str:
            return text[offset:text.index(b"\0", offset)].decode("latin-1")

        def rows(code: str, fmt: str) -> list[tuple]:
            return list(struct.iter_unpack(fmt, parts.get(code, b"")))

        self.types = [(name(a), size, bool(sub)) for a, size, sub in rows("tgft", "<3I")]
        self.raw_fields = [(name(a), t, d) for a, t, d in rows("gras", "<3I")]
        self.blocks = [(name(a), m, s) for a, m, s in rows("blv2", "<3I")]
        self.arrays = [(name(a), n, s) for a, n, s in rows("arr!", "<3I")]
        self.resources = [(name(a), flags, s) for a, flags, s in rows("rcv2", "<3I")]
        self.interops = [(name(a), s) for a, s in
                         ((r[0], r[1]) for r in rows("]==[", "<II16s"))]
        self.data_names = [name(a) for a, in rows("dtnm", "<I")]
        options = [name(a) for a, in rows("sz+x", "<I")]
        self.enums = [(name(a), options[first:first + n]) for a, n, first in rows("sz[]", "<3I")]
        self.structs_raw = [(name(a), first) for _guid, a, first in rows("stv2", "<16sII")]
        self._defs: dict[int, StructDef] = {}

    @staticmethod
    def _packed(data: bytes, start: int, end: int) -> dict[str, bytes]:
        """The kit's first layout: the same tables back to back, sizes in the header.

        Blocks and structs were still one table there (id, name, limit, first field); it is split
        into the two later ones so everything below reads both the same way.
        """
        counts = struct.unpack_from("<10I", data, start + 24)
        at, parts = start + 24 + 36, {}
        if struct.unpack_from("<I", data, start + 20)[0] != 1:
            raise TagError("unknown tag layout version")
        for code, count, size in zip(("str*", "sz+x", "sz[]", "csbn", "dtnm", "arr!", "tgft", "gras", "both"),
                                     counts, (1, 4, 12, 4, 4, 12, 12, 12, 28)):
            parts[code] = data[at:at + count * size]
            at += count * size
        if at != end:
            raise TagError(f"packed layout ends {end - at} bytes early")
        rows = list(struct.iter_unpack("<16s3I", parts.pop("both")))
        parts["blv2"] = b"".join(struct.pack("<3I", name, limit, i) for i, (_g, name, limit, _f) in enumerate(rows))
        parts["stv2"] = b"".join(struct.pack("<16sII", guid, name, first) for guid, name, _l, first in rows)
        return parts

    def struct(self, index: int) -> StructDef:
        got = self._defs.get(index)
        if got is not None:
            return got
        sname, at = self.structs_raw[index]
        fields, by_name, offset = [], {}, 0
        while True:
            fname, type_index, definition = self.raw_fields[at]
            tname, size, owns = self.types[type_index]
            at += 1
            if tname == "terminator X":
                break
            if tname in ("pad", "skip"):
                size = definition
            elif tname == "struct":
                size = self.struct(definition).size
            elif tname == "array":
                _n, count, element = self.arrays[definition]
                size = count * self.struct(element).size
            field = Field(fname, tname, size, offset, definition, owns)
            offset += size
            if tname in ("pad", "skip", "custom", "explanation", "useless pad"):
                continue
            fields.append(field)
            by_name.setdefault(fname, field)
        out = StructDef(sname, offset, tuple(fields), by_name)
        self._defs[index] = out
        return out


class Struct:
    """One element: raw bytes plus its out-of-line chunks, decoded on access."""

    __slots__ = ("tag", "definition", "raw", "_children")

    def __init__(self, tag: "TagFile", definition: StructDef, raw: int, children: dict[int, Any]) -> None:
        self.tag = tag
        self.definition = definition
        self.raw = raw
        self._children = children

    def keys(self) -> list[str]:
        return [f.name for f in self.definition.fields]

    def __contains__(self, name: str) -> bool:
        return name in self.definition.by_name

    def get(self, name: str, default: Any = None) -> Any:
        return self[name] if name in self.definition.by_name else default

    def __getitem__(self, name: str) -> Any:
        field = self.definition.by_name.get(name)
        if field is None:
            raise KeyError(f"{self.definition.name} has no field {name!r}; fields: {self.keys()}")
        return self.value(field)

    def value(self, field: Field) -> Any:
        if field.offset in self._children and field.owns_chunk:
            return self._children[field.offset]
        data, at = self.tag.data, self.raw + field.offset
        if field.type == "array":
            _n, count, element = self.tag.layout.arrays[field.index]
            sub = self.tag.layout.struct(element)
            kids = self._children.get(field.offset)
            return [Struct(self.tag, sub, at + i * sub.size, kids[i] if kids else {}) for i in range(count)]
        fmt = _SCALARS.get(field.type)
        if fmt is not None:
            got = struct.unpack_from(fmt, data, at)
            return got[0] if len(got) == 1 else got
        if field.type == "string":
            return data[at:at + 32].split(b"\0")[0].decode("latin-1")
        if field.type == "long string":
            return data[at:at + 256].split(b"\0")[0].decode("latin-1")
        if field.type == "struct":
            return Struct(self.tag, self.tag.layout.struct(field.index), at, {})
        return data[at:at + field.size]

    def option(self, name: str) -> str | list[str]:
        """An enum's option name, or the names of the set bits of a flags field."""
        field = self.definition.by_name[name]
        options = self.tag.layout.enums[field.index][1]
        value = self[name]
        if "flags" in field.type:
            return [o for i, o in enumerate(options) if value >> i & 1]
        return options[value] if 0 <= value < len(options) else str(value)

    def options(self, name: str) -> list[str]:
        """All names an enum or flags field knows."""
        return list(self.tag.layout.enums[self.definition.by_name[name].index][1])

    def to_dict(self, limit: int = 64) -> dict[str, Any]:
        def plain(v: Any) -> Any:
            if isinstance(v, Struct):
                return v.to_dict(limit)
            if isinstance(v, Block):
                rows = [plain(v[i]) for i in range(min(len(v), limit))]
                return rows if len(v) <= limit else rows + [f"... {len(v)} total"]
            if isinstance(v, list):
                return [plain(x) for x in v]
            if isinstance(v, (bytes, bytearray)):
                return f"<{len(v)} bytes>"
            return v
        return {f.name or f"@{f.offset}": plain(self.value(f)) for f in self.definition.fields}


class Block:
    """A tag block. Elements are built on demand; plain blocks also read as a numpy array."""

    __slots__ = ("tag", "definition", "count", "start", "_kids")

    def __init__(self, tag: "TagFile", definition: StructDef, count: int, start: int,
                 kids: list[dict[int, Any]] | None) -> None:
        self.tag = tag
        self.definition = definition
        self.count = count
        self.start = start
        self._kids = kids

    def __len__(self) -> int:
        return self.count

    def __getitem__(self, i: int) -> Struct:
        if i < 0:
            i += self.count
        if not 0 <= i < self.count:
            raise IndexError(i)
        return Struct(self.tag, self.definition, self.start + i * self.definition.size,
                      self._kids[i] if self._kids else {})

    def __iter__(self) -> Iterator[Struct]:
        return (self[i] for i in range(self.count))

    def raw(self) -> memoryview:
        return memoryview(self.tag.data)[self.start:self.start + self.count * self.definition.size]

    def array(self):
        """Structured numpy view over the elements (scalar fields only, by field name)."""
        import numpy as np

        names, formats, offsets = [], [], []

        def add(prefix: str, definition: StructDef, base: int) -> None:
            for f in definition.fields:
                label, at = prefix + (f.name or f"@{f.offset}"), base + f.offset
                while label in names:
                    label += "'"
                if f.type == "array":
                    _n, count, element = self.tag.layout.arrays[f.index]
                    sub = self.tag.layout.struct(element)
                    if len(sub.fields) == 1 and sub.fields[0].type in _SCALARS:
                        fmt = _SCALARS[sub.fields[0].type]
                        names.append(label)
                        formats.append((fmt[0] + np.dtype(fmt[0] + fmt[-1]).str[1:], (count,)))
                        offsets.append(at)
                    continue
                if f.type == "struct":
                    add(label + ".", self.tag.layout.struct(f.index), at)
                    continue
                fmt = _SCALARS.get(f.type)
                if fmt is None:
                    continue
                base_type = np.dtype(fmt[0] + fmt[-1])
                n = int(fmt[1:-1] or 1)
                names.append(label)
                formats.append(base_type if n == 1 else (base_type, (n,)))
                offsets.append(at)

        add("", self.definition, 0)
        dtype = np.dtype({"names": names, "formats": formats, "offsets": offsets,
                          "itemsize": self.definition.size})
        return np.frombuffer(self.tag.data, dtype=dtype, count=self.count, offset=self.start)


@dataclass(frozen=True)
class TagRef:
    group: str
    path: str  # forward slashes, no extension; empty when unset

    def __bool__(self) -> bool:
        return bool(self.path)


class TagFile:
    def __init__(self, data: bytes, name: str = "") -> None:
        self.data = data
        self.name = name
        if data[0x3C:0x40] != b"MALB":
            raise TagError(f"{name or 'file'}: not a Halo 3 kit tag")
        self.group = _fourcc(data[0x30:0x34])
        body, end = self._chunk(0x40, "tag!")
        lay, lay_end = self._chunk(body, "blay")
        root = _U32.unpack_from(data, lay + 0)[0]
        self.root_size = root
        head = data.find(b"ylgt", lay, min(lay + 256, lay_end))
        if head < 0:
            self.layout = Layout(data, lay, lay_end, packed=True)
        else:
            self.layout = Layout(data, *self._chunk(head, "tgly"))
        content, _ = self._chunk(lay_end, "bdat")
        root_struct = 0  # the packed layout lists the root first
        if head >= 0:
            root_struct = self._root_struct(lay, head, self.layout.blocks[-1][2] if self.layout.blocks else 0)
        block, _ = self._block(content, root_struct)
        if len(block) != 1:
            raise TagError(f"{name}: root block has {len(block)} elements")
        self.root = block[0]

    @classmethod
    def open(cls, path: Path | str) -> "TagFile":
        return cls(Path(path).read_bytes(), str(path))

    def __getitem__(self, name: str) -> Any:
        return self.root[name]

    # ------------------------------------------------------------------ parsing

    def _root_struct(self, lay: int, head: int, fallback: int) -> int:
        """The layout header names the root block definition just before its count table."""
        words = struct.unpack_from(f"<{(head - lay) // 4}I", self.data, lay)
        index = words[6] if len(words) > 6 else -1
        if 0 <= index < len(self.layout.blocks):
            return self.layout.blocks[index][2]
        return fallback

    def _chunk(self, at: int, want: str) -> tuple[int, int]:
        code, _version, size = _CHUNK.unpack_from(self.data, at)
        got = _fourcc(code)
        if got != want:
            raise TagError(f"{self.name}: expected {want!r} at 0x{at:X}, found {got!r}")
        return at + 12, at + 12 + size

    def _block(self, at: int, struct_index: int) -> tuple[Block, int]:
        start, end = self._chunk(at, "tgbl")
        count, simple = struct.unpack_from("<II", self.data, start)
        definition = self.layout.struct(struct_index)
        raw = start + 8
        at = raw + count * definition.size
        kids: list[dict[int, Any]] | None = None
        if at > end:
            raise TagError(f"{self.name}: {definition.name} x{count} (size {definition.size}) overruns its chunk")
        if not simple and at < end:
            kids = []
            for i in range(count):
                child, at = self._struct_chunk(at, definition, raw + i * definition.size)
                kids.append(child)
        if at != end:
            raise TagError(f"{self.name}: {definition.name} left {end - at} bytes unread")
        return Block(self, definition, count, raw, kids), end

    def _struct_chunk(self, at: int, definition: StructDef, raw: int) -> tuple[dict[int, Any], int]:
        inner, end = self._chunk(at, "tgst")
        children, at = self._children(inner, end, definition, raw)
        while end - at >= 12 and _CHUNK.unpack_from(self.data, at)[2] == 0:
            at += 12  # a struct without fields still writes its empty chunk
        if at != end:
            raise TagError(f"{self.name}: {definition.name} element left {end - at} bytes unread")
        return children, end

    def _children(self, at: int, end: int, definition: StructDef, raw: int) -> tuple[dict[int, Any], int]:
        out: dict[int, Any] = {}
        for f in definition.fields:
            if f.type == "array":
                _n, count, element = self.layout.arrays[f.index]
                sub = self.layout.struct(element)
                if self._owns(sub):
                    kids = []
                    for i in range(count):
                        kid, at = self._children(at, end, sub, raw + f.offset + i * sub.size)
                        kids.append(kid)
                    out[f.offset] = kids
                continue
            if not f.owns_chunk:
                continue
            if at >= end:
                break  # older data than layout: the rest keep their inline value
            value, at = self._child(at, f, raw)
            out[f.offset] = value
        return out, at

    def _owns(self, definition: StructDef) -> bool:
        return any(f.owns_chunk or (f.type == "array" and self._owns(
            self.layout.struct(self.layout.arrays[f.index][2]))) for f in definition.fields)

    def _child(self, at: int, f: Field, raw: int) -> tuple[Any, int]:
        code, _version, size = _CHUNK.unpack_from(self.data, at)
        kind, start, end = _fourcc(code), at + 12, at + 12 + size
        if f.type == "struct":
            definition = self.layout.struct(f.index)
            kids, _ = self._struct_chunk(at, definition, raw + f.offset)
            return Struct(self, definition, raw + f.offset, kids), end
        if f.type == "block":
            return self._block(at, self.layout.blocks[f.index][2])
        if kind == "tgrf":
            if size < 4:
                return TagRef("", ""), end
            path = self.data[start + 4:end].decode("latin-1").rstrip("\0").replace("\\", "/")
            return TagRef(_fourcc(self.data[start:start + 4]), path), end
        if kind == "tgsi":
            return self.data[start:end].decode("latin-1").rstrip("\0"), end
        if kind == "tgda":
            return self.data[start:end], end
        if f.type == "pageable resource":
            return self._resource(kind, at, f), end
        raise TagError(f"{self.name}: field {f.name!r} ({f.type}) has chunk {kind!r}")

    def _resource(self, kind: str, at: int, f: Field) -> Any:
        """Exploded resources read like any struct; empty or engine-packed ones return raw bytes."""
        start, end = at + 12, at + 12 + _CHUNK.unpack_from(self.data, at)[2]
        if kind == "tgrc" and end > start:
            definition = self.layout.struct(self.layout.resources[f.index][2])
            inline = {b"tadb": "bdat", b"tdgt": "tgdt"}.get(self.data[start:start + 4])
            content, _ = self._chunk(start, inline) if inline else (start, end)
            after = content if self.data[content:content + 4] == b"tsgt" else content + definition.size
            if self.data[after:after + 4] != b"tsgt":
                return self.data[start:end]  # packed animation data: its reader takes the bytes
            kids, _ = self._struct_chunk(after, definition, content)
            return Struct(self, definition, content, kids)
        return self.data[start:end] if end > start else None
