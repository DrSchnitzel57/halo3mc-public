"""Halo's own HUD, exactly as its artists laid it out: ``hud.json``, ``fonts.hkf``.

``hud.json``:

* ``skins``  colours, curvature, sounds and medals of each kind of player
* ``boards``  every widget collection by kit path: when it shows, where it hangs, what it shows and how it moves
* ``animations``  the key frames those name
* ``sheets``  the pictures: size in pixels and, by sequence, each sprite's left, top, width, height and pin
* ``of``  the board of a gun, a piece of equipment or a body, and as ``<vehicle>@<seat>`` of a seat
* ``says``  which message a thing shows when it can be picked up, entered, turned over, ...
* ``words``  Halo's own English messages

``fonts.hkf``, little endian: ``char[4] "HKFT"  u32 length of JSON  JSON  coverage bytes (width * height)``.  The JSON
has the size of the sheet and, per font, how much larger it is drawn here than on a picture of 720 lines, its height
above and below the line, its glyphs (left, top, width, height, how far right of the pen and below the line they start,
how far the pen moves) and pairs that sit closer together.
"""
from __future__ import annotations

import json
import re
import struct
from pathlib import Path
from typing import Any

from converter.h3ek import files
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.armory import KINDS, NAMELESS, _key
from converter.h3ek.tagfile import Block, Struct, TagError, TagFile

GLOBALS = "ui/chud/globals"
BOARDS = "ui/chud/"
#: What a value is when nothing is written.
USUAL = {"zero", "custom_color_a", "external_input_a", "time", "undefined_use_parent"}
PER_FONT = ("terminal", "body_text", "title", "super_large", "large_body_text", "split_screen_hud_message",
            "full_screen_hud_message", "english_body_text", "hud_number", "subtitle", "main_menu")
PACKAGE = "maps/fonts/font_package_x3.bin"
#: The same fonts for a picture of 720 lines, which is what sizes count in.
PLAIN = "maps/fonts/font_package.bin"
BLOCK = 0xC000
MARGIN = 2


def plain(s: Struct) -> dict[str, Any]:
    out: dict[str, Any] = {}
    for name in s.keys():
        if name.startswith("runtime") or name == "raw animation" or not name:
            continue
        value, kind = s[name], s.definition.by_name[name].type
        key = _key(name)
        if isinstance(value, Struct):
            inner = plain(value)
            if name in NAMELESS:
                out.update(inner)
            elif inner:
                out[key] = inner
        elif isinstance(value, Block):
            rows = [plain(v) for v in value]
            if rows:
                out[key] = rows
        elif isinstance(value, (bytes, bytearray, memoryview)):
            continue
        else:
            if "flags" in kind:
                value = [_key(o) for o in s.option(name)] if value else None
            elif "enum" in kind:
                value = _key(s.option(name))
                value = None if value in USUAL else value
            elif hasattr(value, "path"):
                value = f"{value.path}.{KINDS.get(value.group, value.group.strip())}" if value else None
            elif isinstance(value, float):
                value = float(f"{value:.6g}")
            elif isinstance(value, tuple):
                value = [float(f"{v:.6g}") if isinstance(v, float) else v for v in value]
                value = value if any(value) else None
            if value not in (None, 0, 0.0, ""):
                out[key] = value
    return out


# ---------------------------------------------------------------------------------------------- letters

def _runs(data: bytes, count: int) -> bytes:
    """One glyph's coverage, a byte per pixel: runs of nothing and of everything, and three-bit steps between."""
    out = bytearray()
    for v in data:
        kind, first, second = v >> 6, v >> 3 & 7, v & 7
        if kind == 0:
            out += bytes(v & 63)
        elif kind == 1:
            out += b"\xff" * (v & 63)
        elif kind == 2:
            out.append(first * 255 // 7)
            out += (b"\0" if second & 4 else b"\xff") * (5 - (second & 3))
        else:
            out += bytes((first * 255 // 7, second * 255 // 7))
    return bytes(out[:count])


def fonts(package: bytes, small: bytes) -> bytes:
    version, count = struct.unpack_from("<2I", package, 0)
    if version != 0xC0000004:
        raise ValueError(f"unknown font package {version:#x}")
    heads = [struct.unpack_from("<2I2H", package, 8 + 12 * i) for i in range(count)]
    uses = struct.unpack_from(f"<{len(PER_FONT)}i", package, 8 + 12 * 64)
    out: list[dict[str, Any]] = []
    for at, _, _, _ in heads:
        name = package[at + 4:at + 36].split(b"\0")[0].decode("ascii").rsplit("\\", 1)[-1]
        up, down, lead, _ = struct.unpack_from("<4h", package, at + 36)
        pairs_at, pairs = struct.unpack_from("<2I", package, at + 44)
        starts = package[at + 52:at + 308]
        close: dict[str, int] = {}
        for first in range(256 if pairs else 0):
            end = starts[first + 1] if first < 255 else pairs
            for i in range(starts[first], min(end, pairs)):
                second, nearer = struct.unpack_from("<Bb", package, at + pairs_at + 2 * i)
                close[chr(first) + chr(second)] = nearer
        i = len(out)
        size = up / struct.unpack_from("<h", small, struct.unpack_from("<I", small, 8 + 12 * i)[0] + 36)[0]
        out.append({"name": name, "scale": round(size, 4), "up": up, "down": down, "lead": lead, "glyphs": {}, "pairs": close})
    glyphs = []
    for block in range(BLOCK, len(package), BLOCK):
        table, amount = struct.unpack_from("<2H", package, block)
        for i in range(amount):
            letter, font, at = struct.unpack_from("<2HI", package, block + table + 8 * i)
            advance, _, size, wide, high, x, y = struct.unpack_from("<2hi4h", package, block + at)
            data = package[block + at + 16:block + at + 16 + size]
            if 0xE000 <= letter < 0xF900 and data[:1] == b"\0":
                continue  # buttons of a controller, in colour
            glyphs.append((high, wide, font, letter, advance, x, y, _trim(_runs(data, wide * high), wide, high)))
    # Tallest first in rows is all the packing this needs.
    glyphs.sort(key=lambda g: (-g[7][3], g[2], g[3]))
    width, left, top, row = 2048, MARGIN, MARGIN, 0
    placed = []
    for high, wide, font, letter, advance, x, y, (bits, ink_x, ink_w, ink_h, ink_y) in glyphs:
        if left + ink_w + MARGIN > width:
            left, top, row = MARGIN, top + row + MARGIN, 0
        out[font]["glyphs"].setdefault(chr(letter), [left, top, ink_w, ink_h, x + ink_x, ink_y - y, advance])
        placed.append((left, top, ink_w, ink_h, bits))
        left, row = left + ink_w + MARGIN, max(row, ink_h)
    height = top + row + MARGIN
    height += -height % 4
    sheet = bytearray(width * height)
    for left, top, wide, high, bits in placed:
        for r in range(high):
            sheet[(top + r) * width + left:(top + r) * width + left + wide] = bits[r * wide:(r + 1) * wide]
    head = json.dumps({"size": [width, height], "fonts": out,
                       "uses": dict(zip(PER_FONT, uses))}, separators=(",", ":"), ensure_ascii=False).encode()
    return b"HKFT" + struct.pack("<I", len(head)) + head + bytes(sheet)


def _trim(bits: bytes, wide: int, high: int) -> tuple[bytes, int, int, int, int]:
    """The part of a glyph with ink in it, and how far in it starts."""
    rows = [r for r in range(high) if any(bits[r * wide:(r + 1) * wide])]
    if not rows:
        return b"", 0, 0, 0, 0
    first, last = rows[0], rows[-1]
    columns = [c for c in range(wide) if any(bits[c + first * wide:(last + 1) * wide:wide])]
    a, b = columns[0], columns[-1] + 1
    return b"".join(bits[r * wide + a:r * wide + b] for r in range(first, last + 1)), a, b - a, last - first + 1, first


# ---------------------------------------------------------------------------------------------- the rest

def sprites(root: Struct) -> dict[str, Any]:
    """How large a bitmap is and where its sprites lie on it: left, top, width, height, pin, picture."""
    images = [(b["width"], b["height"]) for b in root["bitmaps"]]
    rows = []
    for q in root.get("sequences") or ():
        row = [[s["left"], s["top"], s["right"] - s["left"], s["bottom"] - s["top"], *s["registration point"],
                max(0, s["bitmap index"])] for s in q["sprites"]]
        rows.append([[float(f"{v:.6g}") for v in s[:6]] + s[6:] for s in row]
                    or [[0, 0, 1, 1, 0.5, 0.5, max(0, q["first bitmap index"])]])
    rows = rows or [[[0, 0, 1, 1, 0.5, 0.5, i]] for i in range(len(images))]
    return {"size": images[0], "sprites": rows}


class Hud:
    def __init__(self, kit: H3EKArchive) -> None:
        self.kit = kit
        self.problems: list[str] = []
        self.bitmaps: set[str] = set()
        self.sounds: set[tuple[str, str]] = set()

    def _root(self, path: str) -> Struct:
        return TagFile(self.kit.read(f"tags/{path}")).root

    def _sheet(self, path: str) -> dict[str, Any]:
        return sprites(self._root(path))

    def words(self, path: str) -> dict[str, str]:
        root = self._root(path)
        text = root["string data utf8"]
        out = {}
        for s in root["string references"]:
            at = s["english offset"]
            if at >= 0:
                out[s["string id"]] = bytes(text[at:text.index(b"\0", at)]).decode("utf-8", "replace")
        return out

    def build(self) -> dict[str, Any]:
        out: dict[str, Any] = {"skins": {}, "boards": {}, "animations": {}, "sheets": {}, "of": {}, "says": {}}
        everything = self._root(GLOBALS + ".chud_globals_definition")
        for skin in everything["skins"]:
            row = plain(skin)
            row["curvature_infos"] = [c for c in row["curvature_infos"] if c.get("res_flags") == ["720p_fullscreen"]]
            out["skins"][row.pop("type")] = row
        out["globals"] = {_key(k): v for k, v in plain(everything).items() if k != "skins"}
        for name in sorted(self.kit.entries):
            if name.startswith("tags/" + BOARDS) and name.endswith(".chud_definition") and "/multiplayer_intro/" not in name:
                out["boards"][name[5:].rsplit(".", 1)[0]] = plain(self._root(name[5:]))
            elif name.startswith("tags/objects/") and name.endswith((".weapon", ".equipment", ".vehicle", ".biped")) \
                    and "/cinematics/" not in name:
                try:
                    self._link(out["of"], out["says"], name[5:])
                except TagError as error:
                    self.problems.append(f"hud of {name}: {error}")
        for path in sorted({p for p in _refs(out)}):
            kind = path.rsplit(".", 1)[-1]
            try:
                if kind == "chad":
                    out["animations"][path[:-5]] = plain(self._root(path[:-5] + ".chud_animation_definition"))
                elif kind == "bitmap":
                    out["sheets"][path[:-7]] = self._sheet(path)
                    self.bitmaps.add(path[:-7])
                elif kind in ("sound", "sound_looping"):
                    self.sounds.add((kind, path.rsplit(".", 1)[0]))
            except KeyError as error:
                self.problems.append(f"hud {path}: {error}")
        out["words"] = self.words("ui/hud/hud_messages.multilingual_unicode_string_list")
        return out

    def _link(self, table: dict[str, Any], says: dict[str, Any], path: str) -> None:
        root = self._root(path)
        name = path.rsplit(".", 1)[0]
        for seat, what, word in _messages(root):
            says.setdefault(f"{name}@{seat}" if seat else name, {}).setdefault(what, word)
        for seat, board in _boards(root):
            table.setdefault(f"{name}@{seat}" if seat else name, board)


def _boards(s: Struct, seat: str = ""):
    """The HUD a tag names, and those of its seats."""
    for name in s.keys():
        value = s[name]
        if name == "chud interface":
            if value:
                yield seat, value.path
        elif isinstance(value, Struct):
            yield from _boards(value, seat)
        elif isinstance(value, Block) and (name == "seats" or "hud interface" in name.lower()):
            for inner in value:
                yield from _boards(inner, inner["label"] if name == "seats" else seat)


def _messages(s: Struct, seat: str = ""):
    for name in s.keys():
        value = s[name]
        if isinstance(value, Struct):
            yield from _messages(value, seat)
        elif isinstance(value, Block) and name == "seats":
            for inner in value:
                yield from _messages(inner, inner["label"])
        elif value and isinstance(value, str) and re.search(r" (message|msg|string)( \(dual\))?$", name):
            yield seat, _key(re.sub(r" (message|msg|string)", "", name)), value


def _refs(value: Any):
    if isinstance(value, dict):
        for v in value.values():
            yield from _refs(v)
    elif isinstance(value, list):
        for v in value:
            yield from _refs(v)
    elif isinstance(value, str) and re.search(r"^[^ ]+/.+\.[a-z_]+$", value):
        yield value


def write(hud: Hud, table: dict[str, Any], out: Path) -> None:
    files.put(out / "hud.json", json.dumps(table, separators=(",", ":")))
    files.put(out / "fonts.hkf", fonts(hud.kit.read(PACKAGE), hud.kit.read(PLAIN)))
