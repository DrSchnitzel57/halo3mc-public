"""The torn corridor: what is cut stays whole, and the ground can be added to again and again."""
import json
import struct

import numpy as np

from converter.h3ek import wreck


def _area(faces):
    a = np.array([f[:, :3] for f in faces]) if len(faces) else np.zeros((0, 3, 3))
    return np.linalg.norm(np.cross(a[:, 1] - a[:, 0], a[:, 2] - a[:, 0]), axis=1).sum() / 2


def test_a_hole_takes_as_much_as_it_leaves():
    x0, x1 = wreck.bounds(wreck.GAP[0])[0] - 1, wreck.bounds(wreck.GAP[1])[1] + 1
    face = np.array([[x0, 98.0, -16.0], [x1, 98.0, -16.0], [x1, 98.0, -5.0]])
    left, gone = wreck.holed(face)
    assert gone and left
    assert np.isclose(_area(left) + _area(gone), _area([face]))
    hole = sum((z1 - z0) * (b - a) for z0, z1, a, b in wreck._strips())
    assert _area(gone) < hole


def test_the_lengths_lie_one_behind_the_other():
    assert np.isclose(wreck.bounds(wreck.LENGTHS - 1)[1], wreck.END)
    assert np.isclose(wreck.bounds(3)[1], wreck.bounds(4)[0])


def test_ground_added_twice_is_there_once():
    text = json.dumps({"triangles": 1, "materials": ["a"], "low": [0, 0, 0], "size": [4, 4, 4]}).encode()
    text += b" " * (-len(text) % 4)
    plain = b"HGN2" + struct.pack("<I", len(text)) + text + np.zeros(9, "<f4").tobytes() + b"\0" + b"\2" + b"rest"
    faces = np.array([[[-9.0, 1, 1], [-8, 1, 1], [-8, 1, 2]]])
    once = wreck.grounded(plain, faces)
    assert wreck.grounded(once, faces) == once
    head = json.loads(once[8:8 + struct.unpack_from("<I", once, 4)[0]])
    assert head["triangles"] == 2 and head["low"][0] == -10 and head["low"][0] + head["size"][0] == 4 and once.endswith(b"rest")
