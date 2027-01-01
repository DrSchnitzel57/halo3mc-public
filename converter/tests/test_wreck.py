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


def test_the_deck_stays_open_and_everything_else_solid():
    box = [[x, y, z] for x in (-200.0, 50.0) for y in (-20.0, 50.0) for z in (-16.0, 17.0)]
    parts = wreck.body({"parts": [{"points": box, "node": "a"}], "id": "", "source": "", "bounds": []})["parts"]
    boxes = [(np.min(p["points"], 0) - wreck.BACK, np.max(p["points"], 0) - wreck.BACK) for p in parts]
    inside = lambda at: any((lo - 1e-3 <= at).all() and (at <= hi + 1e-3).all() for lo, hi in boxes)
    rng = np.random.default_rng(3)
    for at in rng.uniform([wreck.TORN + 0.5, -19, -15.9], [49, 49, 16], (400, 3)):
        free = ((at > wreck.FREE[0]) & (at < wreck.FREE[1])).all()
        assert inside(at) != free, at
    assert not inside(np.array([-100.0, 0, 0]))
