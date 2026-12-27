"""Driving data from the kit."""
from __future__ import annotations

import unittest

from converter.h3ek import vehicles
from converter.tests.test_h3ek_reader import kit


class VehicleTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.kit = kit()

    def read(self, model_id: str) -> dict:
        return vehicles.read_vehicle(self.kit, model_id, vehicles.VEHICLES[model_id])

    def test_a_warthog_has_four_driven_wheels_and_steers_with_the_front(self) -> None:
        hog = self.read("warthog")
        self.assertEqual("human_jeep", hog["kind"])
        self.assertEqual(4, len(hog["wheels"]))
        for wheel in hog["wheels"]:
            front = wheel["at"][2] < 0
            self.assertTrue(wheel["powered"])
            self.assertEqual(front, wheel["steers"])
            self.assertEqual(not front, wheel["ebrake"])
            # Bungie's rear tyres let go far sooner; that is the fishtail.
            self.assertAlmostEqual(21.336 if front else 3.3528, wheel["slip"], places=3)
        self.assertAlmostEqual(3322, hog["mass"], delta=5)
        self.assertLess(hog["centre_of_mass"][1], 1.0)

    def test_speeds_are_in_blocks_and_ratios_are_not(self) -> None:
        ghost = self.read("ghost")["control"]
        self.assertAlmostEqual(15.24, ghost["maximum_forward_speed"], places=3)
        self.assertAlmostEqual(7.62, ghost["maximum_left_slide"], places=3)
        self.assertAlmostEqual(1.2, ghost["steering_control"]["overdampen_exponent"], places=4)

    def test_hovering_vehicles_can_carry_themselves(self) -> None:
        for model_id in ("ghost", "wraith", "prowler"):
            self.assertGreater(sum(p["strength"] for p in self.read(model_id)["pads"]), 1.2, model_id)


if __name__ == "__main__":
    unittest.main()
