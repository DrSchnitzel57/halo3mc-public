"""Random access to ``H3EK.7z`` without 7-Zip.

The kit is one solid 7z of LZMA2 blocks (about 7 GB packed, 29 GB unpacked). Only the parts of the
container it uses are implemented: a packed header, LZMA/LZMA2/copy coders and one stream per
block. Whatever is asked for is written to the cache folder. To get at a file its whole block has to be
unpacked, so whoever knows what he will need asks for all of it at once (:meth:`H3EKArchive.take`).
"""
from __future__ import annotations

import lzma
import os
import re
import shutil
import struct
import subprocess
import tempfile
import zlib
from concurrent.futures import ProcessPoolExecutor
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator

DEFAULT_ARCHIVES = (
    Path("data/h3ek/H3EK.7z"),
    Path("C:/Program Files (x86)/Steam/steamapps/common/H3EK/H3EK.7z"),
)
DEFAULT_CACHE = Path("data/h3ek/files")
_CHUNK = 1 << 20
UNPACKING = "Unpacking the Editing Kit"


class ArchiveError(RuntimeError):
    pass


class NotInKit(KeyError):
    """Bungie's files name something they left out of the kit."""


@dataclass(frozen=True)
class Entry:
    name: str  # always with forward slashes, as stored ("tags/objects/...")
    size: int
    block: int
    offset: int  # inside the unpacked block
    crc: int | None


@dataclass(frozen=True)
class _Block:
    pack_offset: int
    pack_size: int
    size: int
    filters: list


class _Header:
    def __init__(self, data: bytes) -> None:
        self.data = data
        self.at = 0

    def byte(self) -> int:
        self.at += 1
        return self.data[self.at - 1]

    def take(self, n: int) -> bytes:
        out = self.data[self.at:self.at + n]
        if len(out) != n:
            raise ArchiveError("7z header ends early")
        self.at += n
        return out

    def number(self) -> int:
        first = self.byte()
        mask, value = 0x80, 0
        for i in range(8):
            if not first & mask:
                return value | ((first & (mask - 1)) << (8 * i))
            value |= self.byte() << (8 * i)
            mask >>= 1
        return value

    def bits(self, n: int) -> list[bool]:
        out, cur, mask = [], 0, 0
        for _ in range(n):
            if not mask:
                cur, mask = self.byte(), 0x80
            out.append(bool(cur & mask))
            mask >>= 1
        return out

    def optional_bits(self, n: int) -> list[bool]:
        return [True] * n if self.byte() else self.bits(n)

    def expect(self, want: int) -> None:
        got = self.byte()
        if got != want:
            raise ArchiveError(f"7z header: expected 0x{want:02X}, got 0x{got:02X}")


def _filters(method: bytes, props: bytes) -> list:
    if method == b"\x00":
        return []
    if method == b"\x21":  # LZMA2
        bits = props[0]
        size = 0xFFFFFFFF if bits == 40 else (2 | (bits & 1)) << (bits // 2 + 11)
        return [{"id": lzma.FILTER_LZMA2, "dict_size": size}]
    if method == b"\x03\x01\x01":  # LZMA
        d, size = props[0], struct.unpack("<I", props[1:5])[0]
        return [{"id": lzma.FILTER_LZMA1, "dict_size": size,
                 "lc": d % 9, "lp": d // 9 % 5, "pb": d // 45}]
    raise ArchiveError(f"unsupported 7z coder {method.hex()}")


def _streams(h: _Header) -> tuple[list[_Block], list[list[tuple[int, int | None]]]]:
    pack_at, pack_sizes = 0, []
    folders: list[list] = []
    sizes: list[int] = []
    crcs: list[int | None] = []
    subs: list[list[tuple[int, int | None]]] | None = None
    while (kind := h.byte()) != 0x00:
        if kind == 0x06:
            pack_at, count = h.number(), h.number()
            while (k := h.byte()) != 0x00:
                if k == 0x09:
                    pack_sizes = [h.number() for _ in range(count)]
                elif k == 0x0A:
                    for ok in h.optional_bits(count):
                        if ok:
                            h.take(4)
                else:
                    raise ArchiveError(f"pack info property 0x{k:02X}")
        elif kind == 0x07:
            h.expect(0x0B)
            count = h.number()
            if h.byte():
                raise ArchiveError("external folder info is not supported")
            for _ in range(count):
                if h.number() != 1:
                    raise ArchiveError("blocks with several coders are not supported")
                flags = h.byte()
                method = h.take(flags & 0x0F)
                if flags & 0x10:
                    raise ArchiveError("complex coders are not supported")
                folders.append(_filters(method, h.take(h.number()) if flags & 0x20 else b""))
            h.expect(0x0C)
            sizes = [h.number() for _ in range(count)]
            crcs = [None] * count
            while (k := h.byte()) != 0x00:
                if k != 0x0A:
                    raise ArchiveError(f"folder info property 0x{k:02X}")
                crcs = [struct.unpack("<I", h.take(4))[0] if ok else None
                        for ok in h.optional_bits(count)]
        elif kind == 0x08:
            counts = [1] * len(folders)
            k = h.byte()
            if k == 0x0D:
                counts = [h.number() for _ in folders]
                k = h.byte()
            split: list[list[int]] = [[] for _ in folders]
            for i, n in enumerate(counts):
                if n:
                    rest = [h.number() for _ in range(n - 1)] if k == 0x09 else []
                    if n > 1 and k != 0x09:
                        raise ArchiveError("missing sub-stream sizes")
                    split[i] = rest + [sizes[i] - sum(rest)]
            if k == 0x09:
                k = h.byte()
            known = [n == 1 and crcs[i] is not None for i, n in enumerate(counts)]
            digests: list[int | None] = []
            while k != 0x00:
                if k != 0x0A:
                    raise ArchiveError(f"sub-stream property 0x{k:02X}")
                need = sum(n for i, n in enumerate(counts) if not known[i])
                digests = [struct.unpack("<I", h.take(4))[0] if ok else None
                           for ok in h.optional_bits(need)]
                k = h.byte()
            it = iter(digests)
            subs = [[(s, crcs[i] if known[i] else next(it, None)) for s in parts]
                    for i, parts in enumerate(split)]
        else:
            raise ArchiveError(f"stream info section 0x{kind:02X}")
    if len(pack_sizes) != len(folders):
        raise ArchiveError("each block must have exactly one packed stream")
    blocks, at = [], 32 + pack_at
    for i, filters in enumerate(folders):
        blocks.append(_Block(at, pack_sizes[i], sizes[i], filters))
        at += pack_sizes[i]
    return blocks, subs if subs is not None else [[(s, c)] for s, c in zip(sizes, crcs)]


class H3EKArchive:
    def __init__(self, path: Path | str | None = None, cache: Path | str = DEFAULT_CACHE) -> None:
        env = os.environ.get("HALO3MC_H3EK")
        wanted = [Path(path)] if path else [Path(env)] if env else list(DEFAULT_ARCHIVES)
        self.path = next((p for p in wanted if p.is_file()), wanted[0])
        if not self.path.is_file():
            raise FileNotFoundError(f"H3EK.7z not found (looked at {', '.join(map(str, wanted))}); "
                                    "set HALO3MC_H3EK to its location")
        self.cache = Path(cache)
        self.blocks: list[_Block] = []
        self.entries: dict[str, Entry] = {}
        self._read_index()

    # ------------------------------------------------------------------ index

    def _read_index(self) -> None:
        with self.path.open("rb") as f:
            start = f.read(32)
            if start[:6] != b"7z\xBC\xAF\x27\x1C":
                raise ArchiveError(f"{self.path} is not a 7z archive")
            offset, size, crc = struct.unpack("<QQI", start[12:32])
            f.seek(32 + offset)
            data = f.read(size)
            if zlib.crc32(data) != crc:
                raise ArchiveError("7z header checksum mismatch (incomplete download?)")
            while data[0] == 0x17:  # the header itself is packed
                h = _Header(data)
                h.byte()
                blocks, _ = _streams(h)
                data = b"".join(self._unpack(f, blocks[0]))
        h = _Header(data)
        h.expect(0x01)
        kind = h.byte()
        if kind == 0x02:  # archive properties
            while h.byte() != 0x00:
                h.take(h.number())
            kind = h.byte()
        if kind != 0x04:
            raise ArchiveError("7z archive has no main streams")
        self.blocks, subs = _streams(h)
        h.expect(0x05)
        count = h.number()
        names: list[str] = []
        empty = [False] * count
        while (kind := h.byte()) != 0x00:
            body = _Header(h.take(h.number()))
            if kind == 0x0E:
                empty = body.bits(count)
            elif kind == 0x11:
                if body.byte():
                    raise ArchiveError("external names are not supported")
                names = body.data[1:].decode("utf-16-le").split("\0")[:count]
        where = ((b, i) for b, parts in enumerate(subs) for i in range(len(parts)))
        starts = [0] * len(subs)
        for name, is_empty in zip(names, empty):
            if is_empty:
                continue
            block, i = next(where)
            size, crc = subs[block][i]
            clean = name.replace("\\", "/")
            self.entries[clean] = Entry(clean, size, block, starts[block], crc)
            starts[block] += size

    @staticmethod
    def _unpack(f, block: _Block) -> Iterator[bytes]:
        f.seek(block.pack_offset)
        left_in, left_out = block.pack_size, block.size
        decoder = lzma.LZMADecompressor(lzma.FORMAT_RAW, filters=block.filters) if block.filters else None
        while left_out > 0:
            raw = b""
            if left_in and (decoder is None or decoder.needs_input):
                raw = f.read(min(_CHUNK, left_in))
                left_in -= len(raw)
            out = raw if decoder is None else decoder.decompress(raw, 8 * _CHUNK)
            if not out and not left_in and (decoder is None or decoder.needs_input):
                raise ArchiveError("packed data ends early")
            out = out[:left_out]
            left_out -= len(out)
            yield out

    # ------------------------------------------------------------------ files

    def find(self, prefix: str = "", suffix: str = "") -> list[str]:
        return [n for n in self.entries if n.startswith(prefix) and n.endswith(suffix)]

    def _cached(self, entry: Entry) -> Path | None:
        target = self.cache / entry.name
        return target if target.is_file() and target.stat().st_size == entry.size else None

    def extract(self, names: Iterable[str]) -> dict[str, Path]:
        """Make every named file available on disk; returns name -> path."""
        out: dict[str, Path] = {}
        todo: dict[int, list[Entry]] = {}
        for name in dict.fromkeys(names):
            entry = self.entries.get(name)
            if entry is None:
                raise NotInKit(f"not in the H3EK archive: {name}")
            done = self._cached(entry)
            if done:
                out[name] = done
            else:
                todo.setdefault(entry.block, []).append(entry)
        if todo:
            with self.path.open("rb") as f:
                for block, wanted in sorted(todo.items()):
                    for entry, data in self._read_block(f, block, wanted):
                        target = self.cache / entry.name
                        target.parent.mkdir(parents=True, exist_ok=True)
                        part = target.with_name(target.name + ".part")
                        part.write_bytes(data)
                        part.replace(target)
                        out[entry.name] = target
        return out

    def missing(self, names: Iterable[str]) -> list[Entry]:
        """Which of them are not in the cache yet."""
        known = (self.entries.get(name) for name in dict.fromkeys(names))
        return [e for e in known if e and not self._cached(e)]

    def take(self, names: Iterable[str], hands: int = 0, step=lambda what, done, whole: None) -> int:
        """Puts many files into the cache in one go, several blocks at a time; returns how many there were to fetch."""
        todo: dict[int, list[str]] = {}
        for entry in self.missing(names):
            todo.setdefault(entry.block, []).append(entry.name)
        if not todo:
            return 0
        total = sum(map(len, todo.values()))
        # Use Steam H3EK's native 7zr.exe when available for large multi-block extractions (5-10x faster than Python lzma).
        seven_zip = _find_7zr(self.path)
        if seven_zip is not None and len(todo) >= 8:
            flat = [n for group in todo.values() for n in group]
            _extract_with_7zr(seven_zip, self.path, self.cache, flat, step)
            todo = {b: [n for n in group if not self._cached(self.entries[n])] for b, group in todo.items()}
            todo = {b: g for b, g in todo.items() if g}
            if not todo:
                return total
        # The longest first, so that nobody is left with one of them at the end.
        order = sorted(todo, key=lambda b: -max(self.entries[n].offset for n in todo[b]))
        with ProcessPoolExecutor(hands or min(8, os.cpu_count() or 1), initializer=_opened, initargs=(self,)) as pool:
            for n, _ in enumerate(pool.map(_fetched, [todo[b] for b in order])):
                step(UNPACKING, n + 1, len(order))
        return total

    def _read_block(self, f, index: int, wanted: list[Entry]) -> Iterator[tuple[Entry, bytes]]:
        queue = sorted(wanted, key=lambda e: e.offset)
        at, buffer, base = 0, bytearray(), 0
        for chunk in self._unpack(f, self.blocks[index]):
            buffer += chunk
            at += len(chunk)
            while queue and queue[0].offset + queue[0].size <= at:
                entry = queue.pop(0)
                lo = entry.offset - base
                data = bytes(buffer[lo:lo + entry.size])
                if entry.crc is not None and zlib.crc32(data) != entry.crc:
                    raise ArchiveError(f"checksum mismatch: {entry.name}")
                yield entry, data
            if not queue:
                return
            keep = min(queue[0].offset, at)
            if keep > base:
                del buffer[:keep - base]
                base = keep
        raise ArchiveError(f"block {index} ended before {queue[0].name}")

    def read(self, name: str) -> bytes:
        return self.extract([name])[name].read_bytes()


def _find_7zr(archive_path: Path) -> Path | None:
    """Locate Steam H3EK's bundled 7zr.exe (or 7z on PATH) for fast native LZMA2 extraction."""
    candidates = [
        archive_path.parent / "bin" / "x64" / "7zr.exe",
        archive_path.parent / "7zr.exe",
        Path("C:/Program Files (x86)/Steam/steamapps/common/H3EK/bin/x64/7zr.exe"),
    ]
    for cand in candidates:
        if cand.is_file():
            return cand
    found = shutil.which("7zr") or shutil.which("7z")
    return Path(found) if found else None


def _extract_with_7zr(exe: Path, archive: Path, cache: Path, names: list[str], step) -> None:
    """What it could not get is still missing afterwards, and is taken out without it."""
    cache.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile("w", encoding="utf-8", suffix=".txt", delete=False) as listed:
        listed.write("\n".join(names) + "\n")
    plain = [str(exe), "x", "-y", "-aos", f"-o{cache}", str(archive), f"@{listed.name}"]
    try:
        # With these it writes "12%" over and over to its output; older ones do not know them and give up with 7.
        for command in ([*plain, "-bso0", "-bsp1"], plain):
            run = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, stdin=subprocess.DEVNULL,
                                   creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
            with run.stdout as told:
                while said := told.read1(256):
                    if far := re.findall(rb"(\d+)%", said):
                        step(UNPACKING, int(far[-1]), 100)
            if run.wait() != 7:
                return
    except OSError:
        return
    finally:
        Path(listed.name).unlink(missing_ok=True)


class H3EKFolder:
    """Reads an already-extracted H3EK directory directly with zero 7z decompression."""

    def __init__(self, root: Path | str, cache: Path | str | None = None) -> None:
        self.path = Path(root)
        if not self.path.is_dir():
            raise FileNotFoundError(f"H3EK folder not found: {self.path}")
        self.cache = Path(cache) if cache is not None else self.path
        self.blocks: list[_Block] = []
        self.entries: dict[str, Entry] = {}
        self._scan()

    def _scan(self) -> None:
        root_str = str(self.path)
        prefix_len = len(root_str) + (0 if root_str.endswith(os.sep) else 1)
        for dirpath, _, filenames in os.walk(self.path):
            rel_dir = dirpath[prefix_len:].replace("\\", "/")
            for fn in filenames:
                if fn.endswith(".part"):
                    continue
                clean = f"{rel_dir}/{fn}" if rel_dir else fn
                full = os.path.join(dirpath, fn)
                try:
                    size = os.path.getsize(full)
                except OSError:
                    continue
                self.entries[clean] = Entry(clean, size, 0, 0, None)

    def find(self, prefix: str = "", suffix: str = "") -> list[str]:
        return [n for n in self.entries if n.startswith(prefix) and n.endswith(suffix)]

    def extract(self, names: Iterable[str]) -> dict[str, Path]:
        out: dict[str, Path] = {}
        for name in dict.fromkeys(names):
            if name not in self.entries:
                raise NotInKit(f"not in the H3EK folder: {name}")
            out[name] = self.path / name
        return out

    def missing(self, names: Iterable[str]) -> list[Entry]:
        return []

    def take(self, names: Iterable[str], hands: int = 0, step=None) -> int:
        return 0

    def read(self, name: str) -> bytes:
        if name not in self.entries:
            raise NotInKit(f"not in the H3EK folder: {name}")
        return (self.path / name).read_bytes()


def open_kit(path: Path | str | None = None, cache: Path | str = DEFAULT_CACHE) -> H3EKArchive | H3EKFolder:
    """Opens either an already-extracted H3EK directory or an H3EK.7z archive."""
    if path is not None and Path(path).is_dir():
        return H3EKFolder(path, cache)
    return H3EKArchive(path, cache)


_ours: H3EKArchive | None = None


def _opened(archive: H3EKArchive) -> None:
    global _ours
    _ours = archive


def _fetched(names: list[str]) -> None:
    _ours.extract(names)
