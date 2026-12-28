"""Tests for Milestone 3A converter speedups: H3EKFolder, SciPy grow(), heavy filtering, and packed rows."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import numpy as np

from converter.h3ek import archive, hulls, library, maps, packed


class FastConverterTests(unittest.TestCase):
    def test_h3ek_folder_reads_and_finds(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tag = root / "tags" / "weapons" / "ar.weapon"
            tag.parent.mkdir(parents=True)
            tag.write_bytes(b"halo-test")
            (root / "tags" / "weapons" / "skip.part").write_bytes(b"partial")

            kit = archive.open_kit(root)
            self.assertIsInstance(kit, archive.H3EKFolder)
            self.assertEqual(kit.find("tags/", ".weapon"), ["tags/weapons/ar.weapon"])
            self.assertEqual(kit.read("tags/weapons/ar.weapon"), b"halo-test")
            self.assertEqual(kit.take(["tags/weapons/ar.weapon"]), 0)
            with self.assertRaises(archive.NotInKit):
                kit.read("tags/weapons/missing.weapon")

    def test_grow_convex_hull_pushes_cube_faces_outward(self) -> None:
        cube = np.array([[x, y, z] for x in (-1.0, 1.0) for y in (-1.0, 1.0) for z in (-1.0, 1.0)], float)
        grown = hulls.grow(cube, 0.25)
        self.assertEqual(grown.shape, cube.shape)
        np.testing.assert_allclose(np.abs(grown), 1.25, atol=1e-5)

    def test_filter_heavy_skips_unselected_maps_levels_and_external_sfx(self) -> None:
        guardian_dir = maps.MAPS["guardian"][1].rsplit("/", 1)[0]
        sandtrap_dir = maps.MAPS["sandtrap"][1].rsplit("/", 1)[0]
        floodgate_dir = maps.LEVELS["floodgate"][1].rsplit("/", 1)[0]
        lines = [
            "fmod/pc/sfx.fsb",
            "fmod/pc/sfx.fsb.info",
            f"tags/{guardian_dir}/g.scenario_structure_bsp",
            f"tags/{sandtrap_dir}/s.scenario_structure_bsp",
            f"tags/{floodgate_dir}/f.scenario_structure_bsp",
            "tags/objects/weapons/ar.bitmap",
        ]
        kept = library._filter_heavy(lines, {"guardian"}, set(), have_external_sfx=True)
        self.assertEqual(kept, [
            f"tags/{guardian_dir}/g.scenario_structure_bsp",
            "tags/objects/weapons/ar.bitmap",
        ])

    def test_packed_rows_roundtrip_zlib(self) -> None:
        import struct
        import zlib
        arr = np.arange(120, dtype="<i4").reshape(40, 3)
        blob = packed.rows(arr)
        length, = struct.unpack_from("<I", blob, 0)
        raw = zlib.decompress(blob[4:4 + length])
        restored = np.frombuffer(raw, np.uint8).reshape(-1, len(arr)).T.copy().view("<i4").reshape(40, 3)
        np.testing.assert_array_equal(restored, arr)


if __name__ == "__main__":
    unittest.main()
