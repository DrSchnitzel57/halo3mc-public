"""Unit tests for the Milestone 3C Windows Setup detector and packager."""
from __future__ import annotations

import hashlib
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from converter.h3ek import maps
from installer import detect, fabric, packager, space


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
            self.assertEqual(len(list(mods.glob("halo3mc-old.jar.*.disabled"))), 1)
            self.assertTrue(core_pack.exists())

    def test_packs_left_out_are_switched_off(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            halo, mods = Path(tmp) / "converted", Path(tmp) / "mods"
            (halo / "maps").mkdir(parents=True)
            (halo / "maps/guardian.ground").write_bytes(b"ground")
            mods.mkdir()
            with zipfile.ZipFile(mods / "halo3mc-halo.jar", "w") as zf:
                zf.writestr("fabric.mod.json", '{"id":"halo3mc_halo"}')
            packager.package_split_jars(halo, mods, move=True)
            self.assertFalse((mods / "halo3mc-halo.jar").exists())
            self.assertEqual(len(list(mods.glob("halo3mc-halo.jar.*.disabled"))), 1)
            self.assertEqual(packager.installed(mods), {"guardian"})
            self.assertFalse((halo / "maps/guardian.ground").exists())

    def test_launcher_profile_keeps_what_the_player_changed(self) -> None:
        def fetch(url: str) -> bytes:
            if "fabricmc" in url:
                return json.dumps({"id": "fabric-loader-x", "inheritsFrom": "26.4.1"}).encode()
            if url.endswith(".jar"):
                return b"api"
            return json.dumps({"files": [{"primary": True, "url": "https://x/api.jar", "hashes": {"sha512": hashlib.sha512(b"api").hexdigest()}}]}).encode()

        with tempfile.TemporaryDirectory() as tmp:
            known = Path(tmp) / fabric.PROFILES[0]
            known.write_text('{"profiles": {"mine": {"name": "mine"}}, "settings": {"a": 1}}', encoding="utf-8")
            mods = fabric.add(Path(tmp), 4, lambda _: None, fetch)
            self.assertEqual([f.read_bytes() for f in mods.glob("*.jar")], [b"api"])
            text = json.loads(known.read_text(encoding="utf-8"))
            self.assertEqual(text["settings"], {"a": 1})
            self.assertIn("-Xmx4G", text["profiles"][fabric.KEY]["javaArgs"])
            text["profiles"][fabric.KEY]["javaArgs"] = "-Xmx12G"
            known.write_text(json.dumps(text), encoding="utf-8")
            fabric.add(Path(tmp), 4, lambda _: None, fetch)
            again = json.loads(known.read_text(encoding="utf-8"))["profiles"]
            self.assertEqual(again[fabric.KEY]["javaArgs"], "-Xmx12G")
            self.assertEqual(again["mine"], {"name": "mine"})

    def test_versions_are_those_the_mod_is_built_with(self) -> None:
        built = (Path(__file__).parents[2] / "fabric/build.gradle.kts").read_text(encoding="utf-8")
        for name, artifact in (("minecraft", "com.mojang:minecraft"), ("loader", "net.fabricmc:fabric-loader"), ("fabric_api", "net.fabricmc.fabric-api:fabric-api")):
            self.assertIn(f'"{artifact}:{fabric.VERSIONS[name]}"', built)

    def test_every_level_has_a_size(self) -> None:
        self.assertEqual(space.LEVELS.keys(), maps.LEVELS.keys())


if __name__ == "__main__":
    unittest.main()
