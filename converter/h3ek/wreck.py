"""The corridor of the torn frigate as a place one can run through while it comes apart.

Bungie built it into the hull (``frigate_destroyed_back``), out of the same pieces as the corridor of the level. Here it is
cut out, put in front of the open end of that one, and divided where its ribs are, so that each length can break away by
itself. Some of its floor is a piece of its own, for it gives way before anybody gets there.

Writes ``models/<HOME>/<piece>.hkm``, lets the level's ``.ground`` carry whoever runs there, and says in ``objects`` what they are.
"""
from __future__ import annotations

import json
import struct
from pathlib import Path
from typing import Any

import numpy as np

from converter.h3ek import files, models

HULL = "objects/cinematics/human/frigate/frigate_destroyed_back/frigate_destroyed_back"
HOME = "halo3mc/torn"
ROOM = "dawn"
#: How far apart the ribs are, and where in the hull the corridor ends that is whole.
RIB, END = 3.048, 62.181
LENGTHS = 17
#: Everything of it, in the hull.
LOW, HIGH = np.array([10.0, 97.0, -15.9]), np.array([END + 0.3, 102.7, -5.5])
#: From the hull to the level: its whole end meets the open end of the level's corridor.
SHIFT = np.array([-80.424, -32.749, -29.28])
#: The lengths whose floor goes, and how much of it, across: one can still get past along the wall.
GAP = (8, 9)
GONE = (-13.4, -9.1)
#: Nothing of the floor is higher than this.
FLOOR = 98.75
STUFF = "hard_metal_thick"


def shut(corners: np.ndarray) -> np.ndarray:
    """Which faces of the level close the end of its corridor, where the torn one joins it. :param corners: three places for each, in the level"""
    flat = (np.abs(corners[:, :, 0] - (END + SHIFT[0])) < 0.06).all(1)
    return flat & (np.linalg.norm(np.cross(corners[:, 1] - corners[:, 0], corners[:, 2] - corners[:, 0]), axis=1) > 6.0)


def bounds(length: int) -> tuple[float, float]:
    """Where one of its lengths begins and ends in the hull, counted from the torn end."""
    return END - RIB * (LENGTHS - length), END - RIB * (LENGTHS - length - 1)


def middle(length: int) -> np.ndarray:
    return np.array([sum(bounds(length)) / 2, 99.8, (LOW[2] + HIGH[2]) / 2])


def _strips() -> list[tuple[float, float, float, float]]:
    """The hole, in strips of unequal length: from z, to z, from x, to x."""
    a, b = bounds(GAP[0])[0], bounds(GAP[1])[1]
    edges = np.linspace(*GONE, 9)
    torn = (0.1, 0.9, 0.4, 1.3, 0.7, 0.2, 1.0, 0.5), (0.8, 0.3, 1.2, 0.5, 0.0, 0.9, 0.3, 0.7)
    return [(edges[i], edges[i + 1], a + torn[0][i], b - torn[1][i]) for i in range(8)]


def _cut(corners: np.ndarray, axis: int, at: float, above: bool) -> np.ndarray:
    """The part of a many-sided face on one side of a plane. :param corners: everything of each corner in a row, its place first"""
    far = (corners[:, axis] - at) * (1 if above else -1)
    out = []
    for i in range(len(corners)):
        j = (i + 1) % len(corners)
        if far[i] >= 0:
            out.append(corners[i])
        if (far[i] >= 0) != (far[j] >= 0):
            out.append(corners[i] + (corners[j] - corners[i]) * (far[i] / (far[i] - far[j])))
    return np.array(out).reshape(-1, corners.shape[1])


def _triangles(face: np.ndarray) -> list[np.ndarray]:
    return [face[[0, i, i + 1]] for i in range(1, len(face) - 1)]


def holed(face: np.ndarray) -> tuple[list[np.ndarray], list[np.ndarray]]:
    """A triangle of the floor without the hole, and what of it lay there."""
    left, gone = [face], []
    for z0, z1, x0, x1 in _strips():
        rest = []
        for f in left:
            for axis, at, above in ((2, z0, True), (2, z1, False), (0, x0, True), (0, x1, False)):
                rest += _triangles(_cut(f, axis, at, not above))
                f = _cut(f, axis, at, above)
                if len(f) < 3:
                    break
            else:
                gone += _triangles(f)
        left = rest
    return left, gone


def _flat(v: np.ndarray) -> np.ndarray:
    """Each vertex as one row of numbers."""
    return np.concatenate([v[n].reshape(len(v), -1).astype(float) for n in v.dtype.names], 1)


def _vertices(rows: np.ndarray) -> np.ndarray:
    out, at = np.zeros(len(rows), models.VERTEX), 0
    for n in out.dtype.names:
        kind, shape = out.dtype.fields[n][0].subdtype
        wide = int(np.prod(shape))
        values = rows[:, at:at + wide]
        out[n] = values if kind.kind == "f" else np.round(values)
        at += wide
    return out


def pieces(hull: bytes) -> dict[str, tuple[list[dict[str, Any]], dict[int, np.ndarray]]]:
    """What the corridor falls into: for each piece the faces of each material, three rows of :func:`_flat` each, still where they are in the hull."""
    head, v, index = models.read(hull)
    inside = [i for i, m in enumerate(head["materials"]) if m["shader"].rpartition("/")[2].startswith("130_")]
    out: dict[str, dict[int, list[np.ndarray]]] = {}
    for mesh in head["meshes"]:
        for part in mesh["parts"]:
            if part["material"] not in inside:
                continue
            flat = _flat(v[index[part["start"]:part["start"] + part["count"]].astype(int) + mesh["vertex"]])
            faces = flat.reshape(-1, 3, flat.shape[1])
            for face in faces:
                centre = face[:, :3].mean(0)
                if not ((centre > LOW) & (centre < HIGH)).all():
                    continue
                length = int(np.clip((centre[0] - bounds(0)[0]) // RIB, 0, LENGTHS - 1))
                some, gone = [face], []
                if face[:, 1].max() < FLOOR and face[:, 0].max() > bounds(GAP[0])[0] and face[:, 0].min() < bounds(GAP[1])[1]:
                    some, gone = holed(face)
                for name, them in ((f"torn_{length:02}", some), ("torn_floor", gone)):
                    out.setdefault(name, {}).setdefault(part["material"], []).extend(them)
    return {k: (head["materials"], {m: np.array(f) for m, f in mats.items() if f}) for k, mats in out.items()}


def _model(name: str, materials: list[dict[str, Any]], faces: dict[int, np.ndarray], centre: np.ndarray) -> bytes:
    used, rows, index, parts = sorted(faces), [], [], []
    count = 0
    for n, m in enumerate(used):
        flat = faces[m].reshape(-1, faces[m].shape[2]).copy()
        flat[:, :3] -= centre
        some, back = np.unique(_vertices(flat), return_inverse=True)
        parts.append({"material": n, "start": sum(len(i) for i in index), "count": len(back)})
        index.append(back.reshape(-1) + count)
        rows.append(some)
        count += len(some)
    v = np.concatenate(rows)
    v["bones"], v["weights"] = 0, (255, 0, 0, 0)
    low, high = v["position"].min(0), v["position"].max(0)
    mesh = {"vertex": 0, "vertices": len(v), "parts": parts, "box": [round(float(c), 4) for c in (*low, *high)]}
    head = {"name": name, "nodes": [{"name": name, "parent": -1, "t": [0.0, 0.0, 0.0], "r": [0.0, 0.0, 0.0, 1.0]}], "markers": [], "meshes": [mesh],
            "regions": [{"name": "default", "perms": [{"name": "default", "mesh": 0}]}], "materials": [materials[m] for m in used]}
    text = json.dumps(head, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    index = np.concatenate(index)
    return models.MAGIC + struct.pack("<3I", len(text), len(v), len(index)) + text + v.tobytes() + index.astype("<u2").tobytes()


def grounded(ground: bytes, faces: np.ndarray) -> bytes:
    """A level's ground that carries these triangles as well. What an earlier run added goes first."""
    n = struct.unpack_from("<I", ground, 4)[0]
    head = json.loads(ground[8:8 + n])
    count, mine = head["triangles"], head.pop("torn", 0)
    corners = np.frombuffer(ground, "<f4", count * 9, 8 + n).reshape(-1, 9)
    at = 8 + n + count * 36
    kinds, flags, rest = ground[at:at + count], ground[at + count:at + 2 * count], ground[at + 2 * count:]
    kept = count - mine
    if STUFF not in head["materials"]:
        head["materials"].append(STUFF)
    corners = np.concatenate([corners[:kept], faces.reshape(-1, 9)]).astype("<f4")
    head["triangles"], head["torn"] = len(corners), len(faces)
    low, high = corners.reshape(-1, 3).min(0), corners.reshape(-1, 3).max(0)
    size = np.add(head["low"], head["size"])
    head["low"] = [int(min(a, np.floor(b) - 1)) for a, b in zip(head["low"], low)]
    head["size"] = [int(max(a, np.ceil(b) + 1) - c) for a, b, c in zip(size, high, head["low"])]
    text = json.dumps(head, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    return ground[:4] + struct.pack("<I", len(text)) + text + corners.tobytes() + kinds[:kept] + bytes([head["materials"].index(STUFF)]) * len(faces) \
        + flags[:kept] + bytes(len(faces)) + rest


def write(out: Path, objects: dict[str, Any]) -> None:
    """:param objects: ``objects.json``, which learns what each piece is"""
    some = pieces((out / "models" / f"{HULL}.hkm").read_bytes())
    walked = []
    (out / "models" / HOME).mkdir(parents=True, exist_ok=True)
    for name, (materials, faces) in some.items():
        centre = (middle(GAP[0]) + middle(GAP[1])) / 2 if name == "torn_floor" else middle(int(name[-2:]))
        files.put(out / "models" / HOME / f"{name}.hkm", _model(name, materials, faces, centre))
        path = f"{HOME}/{name}"
        objects["ids"][f"film:{path}"] = {"object": f"{path}.scenery", "variant": ""}
        objects["objects"][f"{path}.scenery"] = {"object": path, "type": "scenery", "radius": 0.0, "model": path, "whole": {"default": "default"},
                                                 "variants": [], "default": ""}
        if name != "torn_floor":
            walked += [f[:, :, :3] + SHIFT for f in faces.values()]
        else:
            continue
        # A tunnel: floor, ceiling and two walls, from its own middle.
        x, low, high, wide = RIB / 2, LOW[1] + 0.5 - 99.8, 2.3, 4.57
        walls = [((-x, low, -wide), (x, -1.69, wide)), ((-x, 1.9, -wide), (x, high, wide)), ((-x, low, -wide), (x, high, -3.6)), ((-x, low, 3.6), (x, high, wide))]
        solid = [{"node": name, "name": name, "region": "", "permutation": "", "material": STUFF, "zone": "solid",
                  "points": [[round(float(v), 4) for v in (a, b, c)] for a in (p[0], q[0]) for b in (p[1], q[1]) for c in (p[2], q[2])]} for p, q in walls]
        files.put(out / "hulls" / f"{path}.json", json.dumps({"schema": 1, "id": f"film:{path}", "source": path, "lift": 0.0,
                                                             "bounds": [[-x, low, -wide], [x, high, wide]], "parts": solid}, separators=(",", ":")))
    for room in (ROOM, "wreck"):
        ground = out / "maps" / f"{room}.ground"
        files.put(ground, grounded(ground.read_bytes(), np.concatenate(walked)))


# ---------------------------------------------------------------------- what of the wreck is solid

#: Bungie gave only the whole frigate a body. From the torn half to that one: this much back.
WHOLE_SHIP = "objects/cinematics/human/frigate/frigate/frigate"
BACK = np.array([35.25, 89.5, 0.0])
#: Where the torn half begins, in the whole ship.
TORN = -30.0
#: The deck one climbs out of, two over the corridor: open to where the ship is torn, twelve blocks deep. In the whole ship.
FREE = np.array([[-60.0, 20.83, -14.3], [-9.9, 24.6, -7.0]])


def _clipped(points: np.ndarray, axis: int, at: float, above: bool) -> np.ndarray | None:
    """The corners of the part of something solid without hollows on one side of a plane; None when there is nothing to speak of."""
    from scipy.spatial import ConvexHull, QhullError

    far = (points[:, axis] - at) * (1 if above else -1)
    if (far >= 0).all():
        return points
    if (far <= 0.05).all():
        return None
    kept, gone = points[far >= 0], points[far < 0]
    a, b = far[far >= 0], far[far < 0]
    share = (a[:, None] / (a[:, None] - b[None]))[..., None]
    out = np.concatenate([kept, (kept[:, None] + (gone[None] - kept[:, None]) * share).reshape(-1, 3)])
    try:
        out = out[ConvexHull(out).vertices]
    except QhullError:
        return None
    return out if np.ptp(out, axis=0).min() > 0.2 else None


def body(ship: dict[str, Any]) -> dict[str, Any]:
    """What is solid of the torn half: Bungie's body of the whole ship, cut where it is torn, with one deck left open. :param ship: ``hulls.py`` of it"""
    parts = []
    for part in ship["parts"]:
        whole = _clipped(np.array(part["points"], float).reshape(-1, 3), 0, TORN, True)
        if whole is None:
            continue
        some = [whole]
        low, high = whole.min(0), whole.max(0)
        if (low < FREE[1]).all() and (high > FREE[0]).all():
            some, rest = [], whole
            # Whatever is behind it, over it, under it and to either side.
            for axis, at, above in ((0, FREE[1][0], True), (1, FREE[1][1], True), (1, FREE[0][1], False), (2, FREE[1][2], True), (2, FREE[0][2], False)):
                beside = _clipped(rest, axis, at, above)
                if beside is not None:
                    some.append(beside)
                rest = _clipped(rest, axis, at, not above)
                if rest is None:
                    break
        for points in some:
            parts.append({**part, "points": np.round(points + BACK, 4).tolist()})
    every = np.concatenate([np.array(p["points"]) for p in parts])
    return {**ship, "id": f"film:{HULL}", "source": HULL, "bounds": [every.min(0).round(4).tolist(), every.max(0).round(4).tolist()], "parts": parts}
