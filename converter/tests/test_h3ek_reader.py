"""The Halo 3 Editing Kit reader: container and self-describing tag files.

The container half runs anywhere on a tiny archive built here. The tag half needs your own kit
and skips without it.
"""
from __future__ import annotations

import lzma
import struct
import tempfile
import unittest
import zlib
from pathlib import Path

from converter.h3ek.archive import ArchiveError, H3EKArchive
from converter.h3ek.tagfile import TagFile


def _number(value: int) -> bytes:
    return bytes([value]) if value < 0x80 else bytes([0x80 | value >> 8, value & 0xFF])


def tiny_7z(files: dict[str, bytes]) -> bytes:
    """One solid LZMA2 block plus a plain header, the same container features the kit uses."""
    dict_prop = 0x10  # 1 MiB
    packed = lzma.compress(b"".join(files.values()), lzma.FORMAT_RAW,
                           filters=[{"id": lzma.FILTER_LZMA2, "dict_size": 1 << 20}])
    total = sum(map(len, files.values()))
    crcs = b"".join(struct.pack("<I", zlib.crc32(d)) for d in files.values())
    names = b"".join(n.replace("/", "\\").encode("utf-16-le") + b"\0\0" for n in files)
    streams = (b"\x04"
               b"\x06" + _number(0) + _number(1) + b"\x09" + _number(len(packed)) + b"\x00"
               b"\x07\x0B\x01\x00\x01\x21\x21\x01" + bytes([dict_prop]) + b"\x0C" + _number(total) + b"\x00"
               b"\x08\x0D" + _number(len(files)) + b"\x09"
               + b"".join(_number(len(d)) for d in list(files.values())[:-1])
               + b"\x0A\x01" + crcs + b"\x00\x00")
    info = b"\x05" + _number(len(files)) + b"\x11" + _number(len(names) + 1) + b"\x00" + names + b"\x00"
    header = b"\x01" + streams + info + b"\x00"
    start = struct.pack("<QQI", len(packed), len(header), zlib.crc32(header))
    return b"7z\xBC\xAF\x27\x1C\x00\x04" + struct.pack("<I", zlib.crc32(start)) + start + packed + header


class ArchiveTests(unittest.TestCase):
    FILES = {"tags/a.one": b"first" * 40, "tags/deep/b.two": b"second" * 15, "tags/c.three": b"x"}

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)

    def _open(self, data: bytes) -> H3EKArchive:
        path = self.root / "kit.7z"
        path.write_bytes(data)
        return H3EKArchive(path, self.root / "cache")

    def test_extracts_only_what_was_asked_for(self) -> None:
        kit = self._open(tiny_7z(self.FILES))
        self.assertEqual(sorted(self.FILES), sorted(kit.entries))
        self.assertEqual(self.FILES["tags/deep/b.two"], kit.read("tags/deep/b.two"))
        self.assertEqual(["tags/deep/b.two"],
                         [p.relative_to(kit.cache).as_posix() for p in kit.cache.rglob("*") if p.is_file()])

    def test_damaged_content_is_refused(self) -> None:
        data = bytearray(tiny_7z(self.FILES))
        crc = struct.pack("<I", zlib.crc32(self.FILES["tags/a.one"]))
        at = data.index(crc)
        data[at] ^= 0xFF
        offset, size = struct.unpack_from("<QQ", data, 12)
        struct.pack_into("<I", data, 28, zlib.crc32(bytes(data[32 + offset:32 + offset + size])))
        with self.assertRaises(ArchiveError):
            self._open(bytes(data)).read("tags/a.one")

    def test_unknown_name_is_an_error(self) -> None:
        with self.assertRaises(KeyError):
            self._open(tiny_7z(self.FILES)).extract(["tags/missing"])


def kit() -> H3EKArchive:
    try:
        return H3EKArchive()
    except FileNotFoundError as gone:
        raise unittest.SkipTest(str(gone))


class KitTagTests(unittest.TestCase):
    def test_scarab_hull_tint_is_the_authored_one(self) -> None:
        tag = TagFile(kit().read("tags/objects/giants/scarab/shaders/scarab_hull_dull.shader"))
        self.assertEqual("rmsh", tag.group)
        params = {p["parameter name"]: p for p in tag["render_method"]["parameters"]}
        self.assertEqual("objects/giants/scarab/bitmaps/scarab_diffuse", params["base_map"]["bitmap"].path)
        self.assertIn("albedo_color", params)

    def test_render_model_carries_tangents(self) -> None:
        tag = TagFile(kit().read("tags/objects/weapons/rifle/battle_rifle/battle_rifle.render_model"))
        raw = tag["render geometry"]["per mesh temporary"][0]
        verts, indices = raw["raw vertices"].array(), raw["raw indices"].array()
        self.assertGreater(len(verts), 1000)
        self.assertLess(int(indices["word"].astype("u2").max()), len(verts))
        lengths = (verts["tangent"] ** 2).sum(axis=1) ** 0.5
        self.assertTrue(((lengths > 0.9) & (lengths < 1.1)).mean() > 0.95)


if __name__ == "__main__":
    unittest.main()
