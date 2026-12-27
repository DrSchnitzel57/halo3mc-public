"""The shapes a Halo block can have: a full block, slabs, slopes, corners, thin walls and steps.

The game counts them up in the same order (``dev.halo3mc.arena.Form``); a unit test compares the two.

A block leans on one of its six sides and is as deep there as its four corners say, in quarters; or it is made of
some of its eight eighths. Side 0 is the floor, 1 the ceiling, 2 the block's -z side, 3 +z, 4 -x and 5 +x.
"""
from __future__ import annotations

import itertools

import numpy as np

#: side -> (the axis it looks along, 1 when it starts at the far end, the axes its corners run along)
SIDES = [(1, 0, (0, 2)), (1, 1, (0, 2)), (2, 0, (0, 1)), (2, 1, (0, 1)), (0, 0, (2, 1)), (0, 1, (2, 1))]


def _forms() -> list[tuple]:
    out: list[tuple] = [("lean", 0, d) for d in itertools.product(range(5), repeat=4) if any(d)]
    halves = [d for d in itertools.product((0, 2, 4), repeat=4) if any(d) and d != (4, 4, 4, 4)]
    out += [("lean", 1, d) for d in halves]
    for side in range(2, 6):
        out += [("lean", side, d) for d in halves]
        # Quarters only where it is as deep above as below: walls that turn.
        out += [("lean", side, (a, b, a, b)) for a in range(5) for b in range(5) if a % 2 or b % 2]
    out += [("parts", 0, tuple(i >> k & 1 for k in range(8))) for i in range(1, 255)]
    return out


#: ("lean", side, depths at the corners 00, 10, 01, 11) or ("parts", 0, which eighths: x + 2 y + 4 z).
FORMS = _forms()
NUMBER = {f: i for i, f in enumerate(FORMS)}
FULL = NUMBER[("lean", 0, (4, 4, 4, 4))]


def layer(side: int, depth: int) -> int:
    """The form that is equally deep everywhere."""
    return FULL if depth == 4 else NUMBER[("lean", side, (depth,) * 4)]


def _point(side: int, u: float, v: float, w: float) -> tuple[float, float, float]:
    axis, far, (a, b) = SIDES[side]
    p = [0.0, 0.0, 0.0]
    p[a], p[b], p[axis] = u, v, 1.0 - w if far else w
    return tuple(p)


def split(d) -> bool:
    """Whether the slanted face is folded along the corners 10 and 01 rather than 00 and 11."""
    one, other = abs(d[1] - d[2]), abs(d[0] - d[3])
    return one < other or one == other and d[1] + d[2] > d[0] + d[3]


def polygons(form: tuple) -> list[tuple[int, list[tuple[float, float, float]]]]:
    """(side of the block it lies flat on or -1, corners counter-clockwise seen from outside) of every face."""
    kind, side, d = form
    out = []
    if kind == "lean":
        h = [x / 4 for x in d]
        c = [(0, 0), (1, 0), (0, 1), (1, 1)]
        bottom = [_point(side, u, v, 0) for u, v in c]
        top = [_point(side, u, v, w) for (u, v), w in zip(c, h)]
        halves = [(0, 1, 2), (1, 3, 2)] if split(d) else [(0, 1, 3), (0, 3, 2)]
        thick = [t for t in halves if any(d[i] for i in t)]
        axis, far, _ = SIDES[side]
        out_of = np.zeros(3)
        out_of[axis] = -1.0 if far else 1.0
        low = [[bottom[i] for i in (0, 1, 3, 2)]] if len(thick) == 2 else [[bottom[i] for i in t] for t in thick]
        high = [[top[i] for i in (0, 1, 3, 2)]] if len(thick) == 2 and d[0] + d[3] == d[1] + d[2] else [[top[i] for i in t] for t in thick]
        faces = [_toward(r, -out_of) for r in low] + [_toward(r, out_of) for r in high]
        middle = _point(side, 0.5, 0.5, 0.0)
        for i, j in ((0, 1), (1, 3), (3, 2), (2, 0)):
            away = (np.array(bottom[i]) + np.array(bottom[j])) / 2 - np.array(middle)
            faces.append(_toward([bottom[i], bottom[j], top[j], top[i]], away))
    else:
        have = {(k & 1, k >> 1 & 1, k >> 2 & 1) for k in range(8) if d[k]}
        faces = []
        for axis in range(3):
            a, b = [k for k in range(3) if k != axis]
            for at in range(3):
                for way in (0, 1):
                    # What is solid on one side of this plane and open on the other.
                    cells = set()
                    for u in range(2):
                        for v in range(2):
                            p = [0, 0, 0]
                            p[a], p[b] = u, v
                            p[axis] = at - 1 if way else at
                            q = list(p)
                            q[axis] = at if way else at - 1
                            if tuple(p) in have and tuple(q) not in have:
                                cells.add((u, v))
                    for u0, v0, u1, v1 in _boxes(cells):
                        ring = []
                        for u, v in ((u0, v0), (u1, v0), (u1, v1), (u0, v1)):
                            p = [0.0, 0.0, 0.0]
                            p[a], p[b], p[axis] = u / 2, v / 2, at / 2
                            ring.append(tuple(p))
                        n = np.zeros(3)
                        n[axis] = 1 if way else -1
                        faces.append(_toward(ring, n))
    done = []
    for ring in faces:
        ring = [p for i, p in enumerate(ring) if max(abs(a - b) for a, b in zip(p, ring[i - 1])) > 1e-9]
        if len(ring) < 3:
            continue
        n = _normal(ring)
        if n is None:
            continue
        done.append((_flat(ring, n), ring))
    return done


def _boxes(cells: set) -> list[tuple[int, int, int, int]]:
    out = []
    for box in ((0, 0, 2, 2), (0, 0, 2, 1), (0, 1, 2, 2), (0, 0, 1, 2), (1, 0, 2, 2), (0, 0, 1, 1), (1, 0, 2, 1), (0, 1, 1, 2), (1, 1, 2, 2)):
        own = {(u, v) for u in range(box[0], box[2]) for v in range(box[1], box[3])}
        if own <= cells:
            out.append(box)
            cells = cells - own
    return out


def _normal(ring) -> np.ndarray | None:
    p = np.array(ring)
    n = np.zeros(3)
    for i in range(1, len(p) - 1):
        n += np.cross(p[i] - p[0], p[i + 1] - p[0])
    size = np.linalg.norm(n)
    return None if size < 1e-9 else n / size


def _toward(ring, n):
    own = _normal(ring)
    return ring if own is None or np.dot(own, n) > 0 else ring[::-1]


def _flat(ring, n) -> int:
    for side, (axis, far, _) in enumerate(SIDES):
        at = 1.0 if far else 0.0
        if all(abs(p[axis] - at) < 1e-6 for p in ring) and n[axis] * (1 if far else -1) > 0.99:
            return side
    return -1


def samples(n: int = 4) -> np.ndarray:
    """Middles of n x n x n parts of a block, x fastest, then y, then z."""
    s = (np.arange(n) + 0.5) / n
    z, y, x = np.meshgrid(s, s, s, indexing="ij")
    return np.stack([x, y, z], -1).reshape(-1, 3)


def inside(form: tuple, p: np.ndarray) -> np.ndarray:
    """Which points of a block the form fills."""
    kind, side, d = form
    if kind == "parts":
        k = (p[:, 0] >= 0.5) + 2 * (p[:, 1] >= 0.5) + 4 * (p[:, 2] >= 0.5)
        return np.array(d, bool)[k.astype(int)]
    axis, far, (a, b) = SIDES[side]
    u, v, w = p[:, a], p[:, b], 1 - p[:, axis] if far else p[:, axis]
    h00, h10, h01, h11 = (x / 4 for x in d)
    if split(d):
        lower = h00 + (h10 - h00) * u + (h01 - h00) * v
        upper = h11 + (h01 - h11) * (1 - u) + (h10 - h11) * (1 - v)
        depth = np.where(u + v <= 1, lower, upper)
    else:
        right = h00 + (h10 - h00) * u + (h11 - h10) * v
        left = h00 + (h01 - h00) * v + (h11 - h01) * u
        depth = np.where(u >= v, right, left)
    return w < depth


def masks(n: int = 4) -> np.ndarray:
    """Each form's samples as the bits of one number."""
    p = samples(n)
    weight = np.left_shift(np.uint64(1), np.arange(len(p), dtype=np.uint64))
    return np.array([weight[inside(f, p)].sum(dtype=np.uint64) for f in FORMS], np.uint64)


def rims() -> np.ndarray:
    """Which sixteenths of each of its six sides every form fills, as the bits of one number; laid out alike on facing sides."""
    s = (np.arange(4) + 0.5) / 4
    u, v = (g.reshape(-1) for g in np.meshgrid(s, s))
    out = np.zeros((len(FORMS), 6), np.uint16)
    for side, (axis, far, (a, b)) in enumerate(SIDES):
        p = np.zeros((16, 3))
        p[:, a], p[:, b], p[:, axis] = u, v, 1 - 1e-4 if far else 1e-4
        for i, form in enumerate(FORMS):
            out[i, side] = (inside(form, p) << np.arange(16)).sum()
    return out
