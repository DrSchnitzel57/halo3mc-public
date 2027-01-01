"""What lies about in a camp stands as it does in Halo."""
import math

import numpy as np
from converter.h3ek import camps


def test_a_turn_is_about_what_points_up():
    for yaw in (0.0, 0.4, 2.0, -1.2, 3.0):
        m = np.array([[math.cos(yaw), 0, math.sin(yaw)], [0, 1, 0], [-math.sin(yaw), 0, math.cos(yaw)]])
        x, y, z, w = camps._turn(m)
        assert abs(x) < 1e-4 and abs(z) < 1e-4
        assert np.allclose([y, w], [math.sin(yaw / 2), math.cos(yaw / 2)], atol=1e-4) or np.allclose([-y, -w], [math.sin(yaw / 2), math.cos(yaw / 2)], atol=1e-4)


def test_a_thing_on_its_side_stays_there():
    m = np.array([[1.0, 0, 0], [0, 0, -1.0], [0, 1.0, 0]])
    x, y, z, w = camps._turn(m)
    assert np.allclose([x, y, z, w], [math.sqrt(0.5), 0, 0, math.sqrt(0.5)], atol=1e-4)
