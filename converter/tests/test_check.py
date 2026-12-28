"""What must never be public is stopped, and what is the mod's own is not."""
import importlib.util
import unittest
from pathlib import Path

FILE = Path(__file__).parents[2] / "tools/check.py"


@unittest.skipUnless(FILE.exists(), "not here")
class Check(unittest.TestCase):
    def setUp(self):
        spec = importlib.util.spec_from_file_location("check", FILE)
        self.check = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.check)

    def test_stops(self):
        for name in ("a.map", "x/english.fsb", "fabric/build/libs/mod.jar", "data/notes.txt", "private/a.md",
                     "fabric/src/main/resources/assets/halo3mc/halo/objects.json", "fabric/src/main/resources/assets/halo3mc/halo/sounds/sound/a.hks"):
            self.assertTrue(self.check.faults(name, b"", []), name)
        self.assertTrue(self.check.faults("a.txt", b"By Somebody", ["somebody"]))
        self.assertTrue(self.check.faults("a.png", b"0" * 3_000_000, []))

    def test_lets_through(self):
        for name in ("README.md", "docs/PLAN.md", "fabric/gradle/wrapper/gradle-wrapper.jar", "fabric/src/main/java/dev/halo3mc/client/map/Maps.java",
                     "fabric/src/main/resources/data/halo3mc/recipe/battle_rifle.json",
                     "fabric/src/main/resources/assets/halo3mc/halo/sounds/story/chief_wake_a2.hks"):
            self.assertEqual([], self.check.faults(name, b"", ["somebody"]), name)


if __name__ == "__main__":
    unittest.main()
