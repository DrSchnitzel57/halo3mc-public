"""What a level's plants, decals and mirrors are worked out by, on small made-up things."""
import unittest

import numpy as np

from converter.h3ek import forms, greenery, marks, mirrors, space


class Mirrors(unittest.TestCase):
    def test_a_square_shows_every_way_once(self):
        spots = (np.arange(32) + 0.5) / 32
        x, z = np.meshgrid(spots, spots)
        way = mirrors.unfold(np.stack([x, z], -1))
        self.assertTrue(np.allclose(np.linalg.norm(way, axis=-1), 1))
        self.assertGreater(way[15:17, 15:17, 1].min(), 0.95)  # up is in the middle
        self.assertLess(way[0, 0, 1], -0.9)  # down is in the corners
        # The way back, as halo_mirror.glsl goes it.
        r = way / np.abs(way).sum(-1, keepdims=True)
        folded = np.where(r[..., 1:2] >= 0, r[..., [0, 2]], (1 - np.abs(r[..., [2, 0]])) * np.where(r[..., [0, 2]] >= 0, 1, -1)) * 0.5 + 0.5
        self.assertTrue(np.allclose(folded, np.stack([x, z], -1), atol=1e-6))

    def test_the_rim_goes_on_over_the_edge(self):
        inside = mirrors.unfold(np.array([[0.01, 0.3]]))
        beyond = mirrors.unfold(np.array([[-0.01, 0.7]]))
        self.assertGreater((inside * beyond).sum(), 0.995)

    def test_each_side_of_the_cube_is_seen_where_it_looks(self):
        sides = np.zeros((6, 8, 8, 3))
        for i in range(6):
            sides[i] = i
        # +x -x +y -y +z -z of the cube, whose y is the other way round than Halo's.
        halo = np.array([[1, 0, 0], [-1, 0, 0], [0, -1, 0], [0, 1, 0], [0, 0, 1], [0, 0, -1]], float)
        self.assertEqual(mirrors.seen(sides, halo @ space.AXES.T)[:, 0].tolist(), [0, 1, 2, 3, 4, 5])


class Plants(unittest.TestCase):
    def test_light_is_strongest_towards_where_it_comes_from(self):
        terms = np.zeros((2, 16))
        terms[:, 0:3], terms[:, [3, 7, 11]] = 1.0, 1.0
        terms[:, 5] = terms[:, 9] = terms[:, 13] = 0.9  # from above
        light, way = greenery.lights(terms, np.array([[0, 1.0, 0], [0, -1.0, 0]]))
        self.assertTrue(np.allclose(way, [0, 1, 0]))
        self.assertGreater(light[0, 0], light[1, 0] + 0.2)


class Decals(unittest.TestCase):
    def test_a_sign_is_cut_out_of_the_wall_it_hangs_on(self):
        signs = marks.Marks.__new__(marks.Marks)
        # In the middle of a wall that looks along +z, half a block to each side and a quarter up and down.
        signs.rows = np.array([[5.0, 5.0, 0.1, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0.5, 0.25, 0, 0, 0, 1, 1]])
        signs.found = []
        wall = np.array([[[x, y, 0], [x + 1, y, 0], [x + 1, y + 1, 0], [x, y + 1, 0]] for x in range(10) for y in range(10)], float)
        normal = np.tile([[0.0, 0.0, 1.0]], (len(wall), 1))
        signs.take(wall, normal, np.full(len(wall), 4), np.zeros((len(wall), 4, 18)), 1)
        signs.take(wall, -normal, np.full(len(wall), 4), np.zeros((len(wall), 4, 18)), 1)  # nothing on its back
        self.assertEqual(len(signs.found), 1)
        _, _, at, uv, _, _, count, _ = signs.found[0]
        on = np.arange(at.shape[1])[None] < count[:, None]
        area = sum(abs(np.cross(at[i, k] - at[i, 0], at[i, k + 1] - at[i, 0])[2]) / 2 for i in range(len(at)) for k in range(1, count[i] - 1))
        self.assertAlmostEqual(area, 0.5, 5)
        self.assertTrue(((uv[on] >= -1e-6) & (uv[on] <= 1 + 1e-6)).all())
        top = at[on][:, 1].argmax()
        self.assertAlmostEqual(uv[on][top, 1], 0.0, 5)


class Rims(unittest.TestCase):
    def test_facing_sides_are_laid_out_alike(self):
        rims = forms.rims()
        self.assertTrue((rims[forms.FULL] == 0xFFFF).all())
        ramp = forms.NUMBER["lean", 0, (0, 4, 0, 4)]  # rises towards +x
        self.assertEqual(rims[ramp, 5], 0xFFFF)
        self.assertEqual(rims[ramp, 4], 0)
        self.assertEqual(rims[ramp, 2], rims[ramp, 3])


if __name__ == "__main__":
    unittest.main()
