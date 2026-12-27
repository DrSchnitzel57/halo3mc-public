"""Collision hulls from the kit: placement, and zones that must never become walls."""
from __future__ import annotations

import unittest

import numpy as np

from converter.h3ek import hulls, space
from converter.h3ek.tagfile import TagFile
from converter.tests.test_h3ek_reader import kit


class HullTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.kit = kit()

    def hull(self, model_id: str) -> dict:
        return hulls.read_hull(self.kit, model_id, hulls.SOLID_MODELS[model_id])

    def test_bind_pose_matches_the_engines_own_inverse(self) -> None:
        for tag in ("objects/giants/scarab/scarab", "objects/vehicles/warthog/warthog",
                    "objects/characters/masterchief/masterchief"):
            render = TagFile(self.kit.read(f"tags/{tag}.render_model"))
            for node, (r, t) in zip(render["nodes"], space.bind_pose(render["nodes"])):
                ir, it = space.stored_inverse(node)
                np.testing.assert_allclose(ir @ r, np.eye(3), atol=1e-5)
                np.testing.assert_allclose(ir @ t + it, 0, atol=1e-5)

    def test_the_elephant_is_hollow(self) -> None:
        parts = self.hull("elephant")["parts"]
        zone = [p for p in parts if p["name"] == "localization_volume"]
        self.assertEqual(["carry"], [p["zone"] for p in zone])
        self.assertEqual(["terrain"], [p["zone"] for p in parts if p["name"] == "big_friggin_physics"])
        volume = np.ptp(np.asarray(zone[0]["points"]), axis=0)
        self.assertGreater(volume.min(), 9)
        for part in parts:
            if part["zone"] == "solid":
                self.assertLess(np.ptp(np.asarray(part["points"]), axis=0).prod(), volume.prod() * 0.2)

    def test_the_scarab_lift_points_up_from_the_ground(self) -> None:
        lifts = [p for p in self.hull("scarab")["parts"] if p["zone"] == "lift"]
        self.assertEqual(2, len(lifts))
        up = next(p for p in lifts if p["direction"][1] > 0.99)
        self.assertAlmostEqual(12.192, up["speed"], places=3)
        self.assertLess(min(y for _x, y, _z in up["points"]), 0)

    def test_floors_meet_the_floor_you_see(self) -> None:
        # Render-model heights measured straight down through the Elephant's hold and upper deck.
        parts = [p for p in self.hull("elephant")["parts"] if p["zone"] == "solid"]
        tops = {round(max(y for _x, y, _z in p["points"]), 2) for p in parts}
        for seen in (1.83, 5.18, 10.52):
            self.assertTrue(any(abs(top - seen) < 0.02 for top in tops), f"no floor at {seen}: {sorted(tops)}")

    def test_models_stand_on_their_wheels(self) -> None:
        self.assertAlmostEqual(0.051, self.hull("warthog")["lift"], places=2)
        self.assertAlmostEqual(1.496, self.hull("scarab")["lift"], places=2)

    def test_every_hull_covers_its_model(self) -> None:
        for model_id in ("warthog", "ghost", "banshee", "wraith"):
            lo, hi = map(np.asarray, self.hull(model_id)["bounds"])
            self.assertTrue((hi - lo > 1.0).all(), model_id)
            self.assertLess(abs((hi + lo)[0]), 0.05, f"{model_id} should be centred left to right")


if __name__ == "__main__":
    unittest.main()
