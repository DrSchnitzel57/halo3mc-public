"""The torn corridor: what is cut stays whole, and the ground can be added to again and again."""
import json
import struct

import numpy as np

from converter.h3ek import models, wreck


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


def _model(corners, faces) -> bytes:
    v = np.zeros(len(corners), models.VERTEX)
    v["position"] = corners
    index = np.array(faces, "<u2").reshape(-1)
    head = {"meshes": [{"vertex": 0, "vertices": len(v), "parts": [{"start": 0, "count": len(index)}]}]}
    text = json.dumps(head).encode()
    return models.MAGIC + struct.pack("<3I", len(text), len(v), len(index)) + text + v.tobytes() + index.tobytes()


def test_one_stands_on_what_one_sees_and_the_deck_stays_open():
    # A ship like a step: 20 high up to x = 60, 30 high behind that. Its side faces are left out, they say nothing new.
    top = [(0, 130, -40), (0, 130, 40), (60, 130, 40), (60, 130, -40), (60, 140, -40), (60, 140, 40), (160, 140, 40), (160, 140, -40)]
    faces = [(0, 1, 2), (0, 2, 3), (3, 2, 5), (3, 5, 4), (4, 5, 6), (4, 6, 7)]
    parts = wreck.body(_model(top, faces), {"parts": [{"points": [], "node": "a"}], "id": "", "source": "", "bounds": []})["parts"]
    boxes = [(np.min(p["points"], 0), np.max(p["points"], 0)) for p in parts]
    inside = lambda *at: any((lo - 1e-3 <= at).all() and (at <= hi + 1e-3).all() for lo, hi in boxes)  # noqa: E731 - all of them are boxes here
    for x, high in ((10, 130), (50, 130), (70, 140), (150, 140)):
        assert inside(x, high - 0.1, 20) and not inside(x, high + 0.1, 20) and not inside(x, high + 5, 20)
    assert len(parts) == 3 + 5  # what lies in one plane is one thing
    low, high = wreck.FREE + wreck.BACK
    low[0] = 6.0
    for at in np.random.default_rng(3).uniform(low + 0.1, high - 0.1, (200, 3)):
        assert not inside(*at), at
    assert inside(20, low[1] - 0.1, -10) and inside(20, high[1] + 0.1, -10) and inside(high[0] + 0.1, low[1] + 1, -10)

