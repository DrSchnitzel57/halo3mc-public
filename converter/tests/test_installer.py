"""Unit tests for the Milestone 3C Windows Setup detector and packager."""
from __future__ import annotations

import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from installer import detect, packager


class InstallerTests(unittest.TestCase):
    def test_list_voices_and_sfx_detects_all_languages(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            fmod = Path(tmp)
            for name in ("english", "french", "mexican", "sfx"):
                (fmod / f"{name}.fsb").write_bytes(b"FSB5")
                (fmod / f"{name}.fsb.info").write_bytes(b"INFO")
            (fmod / "german.fsb").write_bytes(b"FSB5")  # missing .info should be skipped

            voices = detect.list_voices(fmod)
            self.assertEqual([v.code for v in voices], ["english", "french", "mexican"])
            self.assertEqual(voices[0].label, "English")
            self.assertEqual(detect.find_sfx(fmod), fmod / "sfx.fsb")

    def test_package_split_jars_and_loose_assets(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            halo = root / "converted"
            (halo / "maps" / "floodgate").mkdir(parents=True)
            (halo / "textures").mkdir(parents=True)
            (halo / "objects.json").write_text('{"ids":{}}', encoding="utf-8")
            (halo / "maps" / "guardian.look").write_bytes(b"core-map")
            (halo / "maps" / "sandtrap.look").write_bytes(b"mp-map")
            (halo / "maps" / "floodgate.ground").write_bytes(b"sp-ground")
            (halo / "maps" / "floodgate" / "part0.look").write_bytes(b"sp-part")
            (halo / "textures" / "flood_only.h3tx").write_bytes(b"tex")
            (halo / "packs.json").write_text(json.dumps({
                "maps": {"maps": ["sandtrap"], "files": []},
                "floodgate": {"maps": ["floodgate"], "files": ["textures/flood_only.h3tx"]},
            }), encoding="utf-8")

            mods = root / "instance" / "mods"
            jars = packager.package_split_jars(halo, mods)
            names = {j.name for j in jars}
            self.assertEqual(names, {"halo3mc-core-assets.jar", "halo3mc-maps.jar", "halo3mc-floodgate.jar"})

            with zipfile.ZipFile(mods / "halo3mc-core-assets.jar") as zf:
                entries = set(zf.namelist())
                self.assertIn("fabric.mod.json", entries)
                self.assertIn("assets/halo3mc/halo/objects.json", entries)
                self.assertIn("assets/halo3mc/halo/maps/guardian.look", entries)
                self.assertNotIn("assets/halo3mc/halo/maps/sandtrap.look", entries)

            with zipfile.ZipFile(mods / "halo3mc-floodgate.jar") as zf:
                entries = set(zf.namelist())
                self.assertIn("assets/halo3mc/halo/maps/floodgate.ground", entries)
                self.assertIn("assets/halo3mc/halo/maps/floodgate/part0.look", entries)
                self.assertIn("assets/halo3mc/halo/textures/flood_only.h3tx", entries)

            loose = packager.install_loose_assets(halo, mods)
            self.assertTrue((loose / "objects.json").is_file())
            self.assertTrue((loose / "maps" / "floodgate" / "part0.look").is_file())

    def test_install_main_jar_disables_old_main_only(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            mods = root / "mods"
            mods.mkdir()
            old_main = mods / "halo3mc-old.jar"
            with zipfile.ZipFile(old_main, "w") as zf:
                zf.writestr("fabric.mod.json", '{"id":"halo3mc"}')
            core_pack = mods / "halo3mc-core-assets.jar"
            with zipfile.ZipFile(core_pack, "w") as zf:
                zf.writestr("fabric.mod.json", '{"id":"halo3mc_core_assets"}')
            fresh = root / "fresh.jar"
            with zipfile.ZipFile(fresh, "w") as zf:
                zf.writestr("fabric.mod.json", '{"id":"halo3mc"}')

            installed = packager.install_main_jar(fresh, mods)
            self.assertEqual(installed, mods / "halo3mc.jar")
            self.assertFalse(old_main.exists())
            self.assertEqual(len(list(mods.glob("halo3mc-old.jar.*.jar.disabled"))), 1)
            self.assertTrue(core_pack.exists())


if __name__ == "__main__":
    unittest.main()
