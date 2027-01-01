"""What one sees of something large as what one stands on.

Bungie gave the ship of the last scene a body of some thirty boxes: enough for a ship that flies by, but whoever walks on it floats five
blocks over its deck or wades in it. Here the faces of its picture become its body: triangles that lie in one plane are joined to larger
faces, and each gets a little depth behind it. What nobody can get at, because it lies inside, is left out.
"""
from __future__ import annotations

import numpy as np

#: How far apart two corners may be to be one, and two faces to lie in one plane: as a place and as the cosine of an angle.
WELD, FLAT, STRAIGHT = 0.01, 0.03, 0.9995
#: How deep each face becomes, the smallest that counts, and the most corners one may have.
DEPTH, LEAST, CORNERS = 0.35, 0.4, 14


def _round(points: np.ndarray, loop: list[int], normal: np.ndarray) -> bool:
    """Whether a face goes round without a corner that points inwards."""
    q = points[loop]
    e = np.roll(q, -1, 0) - q
    f = np.roll(e, -1, 0)
    return bool(((np.cross(e, f) @ normal) >= -1e-3 * np.linalg.norm(e, axis=1) * np.linalg.norm(f, axis=1)).all())


def faces(vertices: np.ndarray, triangles: np.ndarray) -> list[tuple[np.ndarray, np.ndarray, float]]:
    """Corners, the way it faces and its size, for each face that is left once what lies in one plane has been joined."""
    _, one = np.unique(np.round(vertices / WELD).astype(int), axis=0, return_inverse=True)
    one = one.ravel()
    p = np.zeros((one.max() + 1, 3))
    p[one] = vertices
    t = one[triangles]
    n = np.cross(p[t[:, 1]] - p[t[:, 0]], p[t[:, 2]] - p[t[:, 0]])
    size = np.linalg.norm(n, axis=1) / 2
    kept = size > 1e-4
    t, n, size = t[kept], n[kept] / (2 * size[kept, None]), list(size[kept])
    loops, there, edges = [list(map(int, x)) for x in t], [True] * len(t), {}
    for k, loop in enumerate(loops):
        for a in range(3):
            edges.setdefault((loop[a], loop[(a + 1) % 3]), set()).add(k)

    def joined(k: int) -> bool:
        loop = loops[k]
        for a, x in enumerate(loop):
            y = loop[(a + 1) % len(loop)]
            for o in list(edges.get((y, x), ())):
                if o == k or n[o] @ n[k] < STRAIGHT or np.abs((p[loops[o]] - p[x]) @ n[k]).max() > FLAT:
                    continue
                other = loops[o]
                b = other.index(y)
                if other[(b + 1) % len(other)] != x:
                    continue
                new = loop[:a + 1] + [other[(b + 2 + c) % len(other)] for c in range(len(other) - 2)] + loop[a + 1:]
                if len(set(new)) != len(new) or len(new) > CORNERS or not _round(p, new, n[k]):
                    continue
                for number, old in ((k, loop), (o, other)):
                    for c, corner in enumerate(old):
                        edges[corner, old[(c + 1) % len(old)]].discard(number)
                there[o], loops[k], size[k] = False, new, size[k] + size[o]
                for c, corner in enumerate(new):
                    edges.setdefault((corner, new[(c + 1) % len(new)]), set()).add(k)
                return True
        return False

    for k in sorted(range(len(loops)), key=lambda k: -size[k]):
        while there[k] and joined(k):
            pass
    return [(p[loops[k]], n[k], size[k]) for k in range(len(loops)) if there[k]]


def outside(found: list[tuple[np.ndarray, np.ndarray, float]], far: float = 60.0, ways: int = 24) -> list[tuple[np.ndarray, np.ndarray, float]]:
    """Those of them that one can see from somewhere outside."""
    walls = np.concatenate([np.stack([np.broadcast_to(c[0], (len(c) - 2, 3)), c[1:-1], c[2:]], 1) for c, _, size in found if size > 2.0])
    a, e1, e2 = walls[:, 0], walls[:, 1] - walls[:, 0], walls[:, 2] - walls[:, 0]
    dice = np.random.default_rng(117)
    around = dice.normal(size=(ways, 3))
    around /= np.linalg.norm(around, axis=1, keepdims=True)
    f_ = np.cross(around[:, None], e2[None])  # for each way and each wall
    det = (f_ * e1).sum(2)
    f = 1.0 / np.where(np.abs(det) > 1e-9, det, np.inf)

    def open_(at: np.ndarray, normal: np.ndarray) -> bool:
        s = at - a
        q = np.cross(s, e1)
        u, v, t = f * np.einsum("wni,ni->wn", f_, s), f * (around @ q.T), f * (e2 * q).sum(1)
        struck = (u >= 0) & (v >= 0) & (u + v <= 1) & (np.abs(t) > 1e-3) & (np.abs(t) < far)
        # A way that leads behind the face leads before it when one turns round.
        ahead = around @ normal > 0
        return bool((~(struck & np.where(ahead[:, None], t > 0, t < 0)).any(1)).any())

    def seen(corners: np.ndarray, normal: np.ndarray) -> bool:
        middle = corners.mean(0)
        # Something may stand on its middle.
        return any(open_(at + normal * 0.06, normal) for at in (middle, *(middle + (c - middle) * 0.75 for c in corners)))

    return [one for one in found if seen(one[0], one[1])]


def body(vertices: np.ndarray, triangles: np.ndarray, free) -> list[np.ndarray]:
    """The corners of everything that is solid. :param free: says of the corners of a face whether it has to go"""
    found = [f for f in faces(vertices, triangles) if f[2] > LEAST]
    return [np.concatenate([c, c - n * DEPTH]) for c, n, _ in outside(found) if not free(c)]
