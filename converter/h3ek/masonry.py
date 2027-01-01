"""One of Halo's maps built out of blocks.

What is solid in a level is looked at in quarters of a block and laid out in the shapes a Halo block can have
(``forms.py``): cubes, slabs and steps, and slopes where a ramp or a leaning wall is one large plane. Bungie's own
surfaces are then pressed flat onto the faces of those blocks, so that every panel, seam and light lies where it
was and keeps the light that was baked for it. What is too thin or too fine to be a block stays as it was made.

Nothing here reads a tag: ``maps.py`` hands over plain arrays.
"""
from __future__ import annotations

import itertools
import json
from pathlib import Path
from typing import Any, NamedTuple

import numpy as np
from scipy import ndimage

from converter.h3ek import forms, space

FORMS = len(forms.FORMS)
MASKS = forms.masks()
SAMPLES = forms.samples(4)
BITS = np.left_shift(np.uint64(1), np.arange(64, dtype=np.uint64))
ALL = ~np.uint64(0)
#: So far in front of or behind a block's face a surface may lie to be pressed onto it.
REACH = 0.75
#: Surfaces that lean away from a face by more than this are another face's.
FACING = 0.34
#: A surface that leans away further than this is not carried on beyond where it lies.
CARRIED = 0.6
#: Sixteenths of a side that a slope may leave open towards what is around it beyond what steps would.
SPIKY = 2
#: One whose picture is this much finer than is usual for it, or drawn out this much, is an edge: only good for itself.
FINER, DRAWN_OUT = 2.5, 4.0
#: Faces joined to one are no longer than this.
JOINED = 8
#: Blocks further behind any surface than this that nobody can see belong to walls nobody is meant to see.
BEHIND = 2
#: Names of what grew rather than was built; it gets whole blocks.
GROWN = ("tree", "vine", "branch", "stump", "rock", "root", "cliff", "ground", "beach")
#: A piece this well matched by the shapes becomes blocks; a small one (blocks of volume) has to be matched better.
FITS, SMALL_FITS, SMALL = 0.66, 0.86, 26.0
#: The light for moving things is kept for every so many blocks.
STRIDE = 2
#: A surface that stops people without being seen.
_INVISIBLE = 2
_NONE = 1000.0

STEP = np.array([(0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1), (-1, 0, 0), (1, 0, 0)])
OPPOSITE = np.array([1, 0, 3, 2, 5, 4])

#: Written for a place in the light map where something has none yet; and what counts as no light, against what is around.
NEW, DARK = -9.0, 0.12


def forks(tree) -> np.ndarray:
    """Every fork of a tree of planes in one number: the plane, what is behind it and what before it. Large levels keep the three apart."""
    if not len(tree) or "plane" not in tree[0].keys():
        return np.array([q["node data designator"] for q in tree], np.int64)
    rows = np.array([(q["plane"], q["back child"], q["front child"]) for q in tree], np.int64) & 0xFFFFFFFF
    if rows[:, 0].max() > 0xFFFF or ((rows[:, 1:] & 0x7FFFFFFF).max(where=rows[:, 1:] != 0xFFFFFFFF, initial=0) > 0x7FFFFF):
        raise ValueError("a level with more planes than can be told apart")
    child = rows[:, 1:] & 0x7FFFFF | rows[:, 1:] >> 31 << 23
    return (rows[:, 0] | child[:, 0] << 16 | child[:, 1] << 40).astype(np.int64)


class Solid(NamedTuple):
    """Halo's dividing planes for something solid, and its faces."""
    planes: np.ndarray
    nodes: np.ndarray
    points: np.ndarray
    faces: list
    matrix: np.ndarray | None = None
    place: np.ndarray | None = None

    def triangles(self, shift: np.ndarray):
        """Corners in the game's place, and material and flags of each."""
        if not len(self.points) or not self.faces:
            return np.zeros((0, 3, 3)), np.zeros(0, int), np.zeros(0, int)
        p = self.points if self.matrix is None else self.points @ self.matrix.T + self.place
        p = space.points(p) + shift
        runs, stuff, flags = [], [], []
        for ring, material, flag in self.faces:
            for k in range(1, len(ring) - 1):
                runs.append((ring[0], ring[k], ring[k + 1]))
                stuff.append(material)
                flags.append(flag & 255)
        return p[np.array(runs)], np.array(stuff), np.array(flags)

    def holds(self, points: np.ndarray, shift: np.ndarray) -> np.ndarray:
        p = space.unpoints(points - shift)
        if self.matrix is not None:
            p = (p - self.place) @ np.linalg.inv(self.matrix).T
        out = np.zeros(len(p), bool)
        for i in range(0, len(p), 1 << 20):
            out[i:i + (1 << 20)] = _solid(p[i:i + (1 << 20)], self.planes, self.nodes)
        return out


    def bits(self, cells: np.ndarray, shift: np.ndarray) -> np.ndarray:
        """Which quarters of blocks it fills, 64 bits for each block (:data:`SAMPLES`)."""
        corner = space.unpoints(cells - shift)
        wide = space.unpoints(np.eye(3) + 0.0) - space.unpoints(np.zeros((1, 3)))
        if self.matrix is not None:
            back = np.linalg.inv(self.matrix).T
            corner, wide = (corner - self.place) @ back, wide @ back
        out = np.zeros(len(cells), np.uint64)
        for i in range(0, len(cells), 1 << 17):
            out[i:i + (1 << 17)] = _solid_quarters(corner[i:i + (1 << 17)], wide, self.planes, self.nodes)
        return out


class Piece(NamedTuple):
    """Something seen: Bungie's vertices, where their light is, triangles, and which are of which material."""
    vertices: np.ndarray
    places: np.ndarray | None
    terms: np.ndarray | None
    indices: np.ndarray
    parts: list
    #: Which solid belongs to it, -1 for the level itself.
    instance: int


def _solid(points: np.ndarray, planes: np.ndarray, nodes: np.ndarray) -> np.ndarray:
    """Which points the dividing planes call solid."""
    plane, back, front = nodes & 0xFFFF, nodes >> 16 & 0xFFFFFF, nodes >> 40 & 0xFFFFFF
    out = np.zeros(len(points), bool)
    who, at = np.arange(len(points)), np.zeros(len(points), np.int64)
    for _ in range(4096):
        if not len(who):
            break
        p = planes[plane[at] & 0x7FFF]
        side = np.einsum("ij,ij->i", points[who], p[:, :3]) >= p[:, 3]
        to = np.where(side, front[at], back[at])
        out[who[to == 0xFFFFFF]] = True
        going = (to & 0x800000) == 0
        who, at = who[going], to[going]
    return out


#: The 64 samples of a block, eight by eight, and each on its own.
_EIGHTS = np.argsort(((SAMPLES >= 0.5) * (4, 2, 1)).sum(1), kind="stable").reshape(8, 8)


def _solid_quarters(corner: np.ndarray, wide: np.ndarray, planes: np.ndarray, nodes: np.ndarray) -> np.ndarray:
    """
    The same as :func:`_solid` for all samples of many blocks at once: a block goes down the tree whole for as long as no
    plane cuts through it, then its eighths, and only then each sample.

    :param corner: the low corner of each block, and ``wide`` its three sides, as the planes have them
    """
    plane, back, front = nodes & 0xFFFF, nodes >> 16 & 0xFFFFFF, nodes >> 40 & 0xFFFFFF
    out = np.zeros(len(corner), np.uint64)
    every = SAMPLES @ wide

    def down(points, at, reach):
        """Each as far as all of its samples go the same way; where it ends (a leaf has bit 23 set)."""
        at = at.copy()
        going = np.arange(len(points))
        while len(going):
            p = planes[plane[at[going]] & 0x7FFF]
            far = np.einsum("ij,ij->i", points[going], p[:, :3]) - p[:, 3]
            much = np.abs(p[:, :3] @ reach.T).max(1) if len(reach) else 0.0
            whole = (far >= much) | (far < -much)
            going, far = going[whole], far[whole]
            at[going] = np.where(far >= 0, front[at[going]], back[at[going]])
            going = going[(at[going] & 0x800000) == 0]
        return at

    def settled(rows, at, masks):
        """Those that came to a leaf are done; returns which are not."""
        full = at == 0xFFFFFF
        out[rows[full]] |= masks
        return (at & 0x800000) == 0

    rows, at = np.arange(len(corner)), np.zeros(len(corner), np.int64)
    middle = every.mean(0)
    at = down(corner + middle, at, every - middle)
    left = settled(rows, at, ALL)
    rows, at = rows[left], at[left]
    for eighth in _EIGHTS if len(rows) else ():
        some = every[eighth]
        middle = some.mean(0)
        there = down(corner[rows] + middle, at, some - middle)
        left = settled(rows, there, BITS[eighth].sum(dtype=np.uint64))
        for sample in eighth if left.any() else ():
            end = down(corner[rows[left]] + every[sample], there[left], every[:0])
            settled(rows[left], end, BITS[sample])
    return out


def _in(points: np.ndarray, low, high) -> np.ndarray:
    """Which of many places lie in a box."""
    low, high = np.broadcast_to(low, 3), np.broadcast_to(high, 3)
    out = (points[:, 0] >= low[0]) & (points[:, 0] < high[0])
    for k in (1, 2):
        out &= (points[:, k] >= low[k]) & (points[:, k] < high[k])
    return out


def _lots(tri: np.ndarray, low, high, much: float = 60000.0) -> list[np.ndarray]:
    """The numbers of some triangles in lots, none with much more than so many square blocks inside a box."""
    if not len(tri):
        return []
    low, high = np.asarray(low, float), np.asarray(high, float)
    area = np.linalg.norm(np.cross(tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0]), axis=1) / 2
    side = np.sort(np.maximum(np.minimum(tri.max(1), high) - np.maximum(tri.min(1), low), 0), 1)
    # What of it lies in the box can be no larger than the box of that.
    area = np.minimum(area, 1.8 * side[:, 2] * np.maximum(side[:, 1], 1.0)) + 0.05
    lot = (np.cumsum(area) // much).astype(np.int64)
    return np.split(np.arange(len(tri)), np.nonzero(np.diff(lot))[0] + 1)


def _split(tri: np.ndarray, most: float, low, high) -> tuple[np.ndarray, np.ndarray]:
    """Triangles cut until no side is longer, only those near a box; and which each came from."""
    done, which, idn = [], [], np.arange(len(tri))
    low, high = np.asarray(low) - 1.0, np.asarray(high) + 1.0
    while len(tri):
        near = np.ones(len(tri), bool)
        for axis in range(3):
            a, b, c = tri[:, 0, axis], tri[:, 1, axis], tri[:, 2, axis]
            near &= (np.maximum(np.maximum(a, b), c) > low[axis]) & (np.minimum(np.minimum(a, b), c) < high[axis])
        if not near.all():
            tri, idn = tri[near], idn[near]
        sides = np.empty((len(tri), 3))
        for i in range(3):
            side = tri[:, i] - tri[:, (i + 1) % 3]
            sides[:, i] = np.einsum("ij,ij->i", side, side)
        k = sides.argmax(1)
        ok = sides[np.arange(len(tri)), k] <= most * most
        done.append(tri[ok])
        which.append(idn[ok])
        tri, idn, k = tri[~ok], idn[~ok], k[~ok]
        r = np.arange(len(tri))
        a, b, c = tri[r, k], tri[r, (k + 1) % 3], tri[r, (k + 2) % 3]
        m = (a + b) / 2
        tri, idn = np.concatenate([np.stack([a, m, c], 1), np.stack([m, b, c], 1)]), np.concatenate([idn, idn])
    return (np.concatenate(done), np.concatenate(which)) if done else (tri, idn)


# ------------------------------------------------------------------ the shapes, as tables

def _tables():
    every = [forms.polygons(f) for f in forms.FORMS]
    most = max(len(p) for p in every)
    ring, count = np.zeros((FORMS, most, 4, 3)), np.zeros((FORMS, most), int)
    side, normal, number = np.full((FORMS, most), -1), np.zeros((FORMS, most, 3)), np.zeros(FORMS, int)
    covers, form = np.zeros((FORMS, most), np.uint64), np.zeros((FORMS, 6), np.uint64)
    g = (np.arange(8) + 0.5) / 8
    u, v = np.meshgrid(g, g)
    spots = np.stack([u.ravel(), v.ravel()], 1)
    for i, polygons in enumerate(every):
        number[i] = len(polygons)
        for j, (s, corners) in enumerate(polygons):
            r = np.array(corners)
            count[i, j], side[i, j], normal[i, j] = len(r), s, forms._normal(corners)
            ring[i, j, :len(r)], ring[i, j, len(r):] = r, r[-1]
            if s < 0:
                continue
            q = r[:, list(forms.SIDES[s][2])]
            e = np.roll(q, -1, 0) - q
            inner = e[None, :, 0] * (spots[:, None, 1] - q[None, :, 1]) - e[None, :, 1] * (spots[:, None, 0] - q[None, :, 0])
            covers[i, j] = BITS[(inner >= -1e-9).all(1) | (inner <= 1e-9).all(1)].sum(dtype=np.uint64)
            form[i, s] |= covers[i, j]
    return ring, count, side, normal, number, covers, form


RING, COUNT, SIDE, NORMAL, NUMBER, COVERS, SIDES = _tables()


def _cost(layer: float, part: float) -> np.ndarray:
    """What each shape costs on top of what it gets wrong; slopes are out of the question."""
    out = np.full(FORMS, _NONE)
    for i, (kind, side, d) in enumerate(forms.FORMS):
        if kind == "parts":
            out[i] = part + (0 if sum(d) == 4 else 1)
        elif len(set(d)) == 1 and (side == 0 or d[0] == 2):
            out[i] = 0 if d[0] == 4 else layer + (0 if d[0] == 2 else 0.5)
    return out


BUILT, WILD = _cost(0.5, 3.0), _cost(6.0, 12.0)
#: Grass and sand one walks on go up in halves, never more than a step at a time.
MEADOW = np.full(FORMS, _NONE)
MEADOW[forms.FULL], MEADOW[forms.layer(0, 2)] = 0, 1.5


def fit(bits: np.ndarray, cost: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """The shape closest to each block's samples, and how many samples it gets wrong."""
    each, back = np.unique(bits, return_inverse=True)
    out, wrong = np.zeros(len(each), int), np.zeros(len(each), int)
    for i in range(0, len(each), 4096):
        off = np.bitwise_count(each[i:i + 4096, None] ^ MASKS[None])
        best = (off + cost[None]).argmin(1)
        out[i:i + 4096], wrong[i:i + 4096] = best, off[np.arange(len(best)), best]
    return out[back], wrong[back]


# ------------------------------------------------------------------ which blocks

class Blocks:
    """The Halo blocks there are, and which of them a surface of Bungie's is made of."""

    def __init__(self) -> None:
        self.rows = json.loads((Path(__file__).parents[2] / "fabric/src/main/resources/halo_blocks.json").read_text())
        self.number = {r["name"]: i for i, r in enumerate(self.rows)}

    def of(self, shader: str, stuff: str = "") -> int:
        name, best, found = shader.rpartition("/")[2], 0, None
        for r in self.rows:
            for word in r["fits"]:
                if word in name and len(word) > best:
                    best, found = len(word), r["name"]
        if found is None:
            old = any(w in shader for w in ("forerunner", "guardian", "070_waste", "100_citadel"))
            found = "coastal_plaster" if "stone" in stuff or "concrete" in stuff else "ancient_bark" if "organic" in stuff \
                else "forerunner_metal" if old else "unsc_metal_wall"
        return self.number[found]


# ------------------------------------------------------------------ building

def settled(solids: list[Solid], shift: np.ndarray, low: np.ndarray, high: np.ndarray) -> np.ndarray:
    """Moved by less than a block, so that most floors and walls lie on lines the shapes have."""
    out = shift.astype(float).copy()
    tri = np.concatenate([s.triangles(shift)[0] for s in solids])
    tri = tri[((tri.max(1) > low) & (tri.min(1) < high)).all(1)]
    n = np.cross(tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0])
    area = np.linalg.norm(n, axis=1) / 2
    n /= np.maximum(area * 2, 1e-9)[:, None]
    for axis, line in ((0, 0.5), (1, 0.25), (2, 0.5)):
        flat = (np.abs(n[:, axis]) > 0.999) & (area < 400)
        at, weight = tri[flat].mean(1)[:, axis], np.minimum(area[flat], 60)

        def good(move: float) -> float:
            return float((weight * np.maximum(0, 1 - np.abs((at + move + line / 2) % line - line / 2) / 0.05)).sum())

        out[axis] += max(np.arange(0, line, 0.01), key=good) if flat.any() else 0
    return np.round(out, 2)


def samples(solid: Solid, shift: np.ndarray, low=None, high=None) -> tuple[np.ndarray, np.ndarray]:
    """Blocks something fills, all of them or those of a box, and which quarters of them."""
    got = _sampled(solid, shift, low, high)
    if got is None:
        return np.zeros((0, 3), int), np.zeros(0, np.uint64)
    low, whole, edge, bits = got
    inner = np.argwhere(whole)
    return np.concatenate([inner, edge[bits != 0]]) + low, np.concatenate([np.full(len(inner), ALL), bits[bits != 0]])


def _sampled(solid: Solid, shift: np.ndarray, low=None, high=None):
    """The low corner of a box, which blocks of it are solid without a surface in them, and the others with their quarters; None for nothing."""
    tri = solid.triangles(shift)[0]
    if not len(tri) or not len(solid.nodes):
        return None
    own_low, own_high = np.floor(tri.reshape(-1, 3).min(0)).astype(int), np.floor(tri.reshape(-1, 3).max(0)).astype(int) + 1
    low = own_low if low is None else np.maximum(own_low, low)
    high = own_high if high is None else np.minimum(own_high, high)
    if (high <= low).any():
        return None
    size = high - low
    rim = np.zeros(size, bool)
    for lot in _lots(tri, low, high):
        small, _ = _split(tri[lot], 0.45, low, high)
        dots = np.concatenate([small.reshape(-1, 3), small.mean(1)]) - low
        cell = np.floor(dots)
        part = dots - cell
        # What lies just beside a border belongs to both.
        lots = [cell] + [cell[near] + step for axis in range(3) for near, step in ((part[:, axis] < 0.02, -np.eye(3)[axis]), (part[:, axis] >= 0.98, np.eye(3)[axis]))]
        for some in lots:
            some = some[_in(some, 0, size)].astype(np.int64)
            rim.reshape(-1)[(some[:, 0] * size[1] + some[:, 1]) * size[2] + some[:, 2]] = True
    edge = np.argwhere(rim)
    return low, _inner(solid, shift, rim, low), edge, solid.bits(edge + low, shift)


def _inner(solid: Solid, shift: np.ndarray, rim: np.ndarray, low: np.ndarray) -> np.ndarray:
    """The blocks no surface passes through that are solid. Those that touch are all alike, so a few of each lot are asked."""
    lots, count = ndimage.label(~rim)
    flat = lots.reshape(-1)
    # Some all over the place, and one of each at the least.
    seen = np.arange(0, len(flat), max(1, len(flat) // 400000))
    one = np.zeros(count + 1, np.int64)
    for i in range(0, len(flat), 1 << 22):
        some = flat[i:i + (1 << 22)]
        one[some] = np.arange(i, i + len(some))
    seen = np.unique(np.concatenate([seen[flat[seen] > 0], one[1:]]))
    place = np.stack(np.unravel_index(seen, rim.shape), 1)
    held = solid.holds(place + low + 0.5, shift)
    asked, yes = np.bincount(flat[seen], minlength=count + 1), np.bincount(flat[seen], held, count + 1)
    out = (yes == asked) & (asked > 0)
    # Where they do not agree a wall has a gap, and each is asked.
    torn = np.nonzero((yes > 0) & (yes < asked))[0]
    solid_ = out[flat].reshape(rim.shape)
    if len(torn):
        mixed = np.zeros(count + 1, bool)
        mixed[torn] = True
        there = np.nonzero(mixed[flat])[0]
        for i in range(0, len(there), 1 << 20):
            some = there[i:i + (1 << 20)]
            solid_.reshape(-1)[some] = solid.holds(np.stack(np.unravel_index(some, rim.shape), 1) + low + 0.5, shift)
    return solid_


def _fits(bits: np.ndarray) -> bool:
    """Whether the shapes come near enough to something to stand for it."""
    volume = np.bitwise_count(bits).sum() / 64
    if volume <= 0.9:
        return False
    _, wrong = fit(bits, np.where(BUILT < _NONE, BUILT, 2.5))
    lost = np.minimum(wrong, np.bitwise_count(bits)).sum() / 64
    return bool(1 - lost / volume >= (SMALL_FITS if volume < SMALL else FITS))


def buildable(solids: list[Solid], shift: np.ndarray) -> list[bool]:
    """Which of the things in a level become blocks: the level itself, and what the shapes come near enough to."""
    return [True] + [_fits(samples(s, shift)[1]) for s in solids[1:]]


class Masonry:
    """
    :param solids: the level's own solid first, then one for each thing set down in it
    :param shaders: (group, path) of every material, None for what is not drawn
    :param opaque: which materials cannot be seen through
    :param spots: where things stand in it, in the game's axes
    :param built: for a part of something larger: which of the things become blocks, by :func:`buildable`; ``shift`` is final then
    """

    def __init__(self, pieces: list[Piece], solids: list[Solid], shaders: list, opaque: list[bool],
                 spots: np.ndarray, shift: np.ndarray, low: np.ndarray, high: np.ndarray, say=lambda *_: None, built: list[bool] | None = None) -> None:
        self.pieces, self.solids, self.shaders, self.opaque = pieces, solids, shaders, opaque
        self.low, self.high, self.size = low, high, high - low
        self.blocks, self.say, self._lit = Blocks(), say, None
        self.shift = settled(solids, shift, low, high) if built is None else shift
        self.spots = spots + self.shift
        self.known = built
        self.built = [True] * len(solids)
        say("shift", self.shift, "box", self.size)
        filled = self._filled()
        say("solid", int((filled != 0).sum()))
        self._surfaces()
        self.grid = self._shapes(filled)
        del filled
        self._peel()
        self._earth()
        say("earth", int(self.deep.sum()))
        say("blocks", int((self.grid > 0).sum()), "whole", int((self.grid == forms.FULL + 1).sum()))
        self.faces = self._seen()
        say("faces", len(self.faces))

    def _index(self, cells: np.ndarray) -> np.ndarray:
        return (cells[:, 0] * self.size[1] + cells[:, 1]) * self.size[2] + cells[:, 2]

    def _within(self, cells: np.ndarray) -> np.ndarray:
        return _in(cells, 0, self.size)

    # -------------------------------------------------------------- what is solid

    def _filled(self) -> np.ndarray:
        out = np.zeros(self.size, np.uint64)
        for i, solid in enumerate(self.solids):
            if self.known is not None and not self.known[i]:
                self.built[i] = False
                continue
            got = _sampled(solid, self.shift, self.low, self.high)
            if got is None:
                self.built[i] = i == 0 or self.known is not None
                continue
            low, whole, edge, bits = got
            if i and self.known is None:
                self.built[i] = _fits(np.concatenate([np.full(int(whole.sum()), ALL), bits[bits != 0]]))
            if self.built[i]:
                own = out[tuple(slice(int(a), int(a) + n) for a, n in zip(low - self.low, whole.shape))]
                own[whole] = ALL
                own[tuple(edge.T)] |= bits
        return out

    # -------------------------------------------------------------- what is seen

    def _surfaces(self) -> None:
        """All triangles that are to lie on blocks, and which blocks each passes through."""
        vertices, runs, stuff, offset = [], [], [], 0
        for piece in self.pieces:
            v = piece.vertices
            row = np.zeros((len(v), 27), np.float32)
            row[:, :3], row[:, 3:5] = v["position"] + self.shift, v["uv"]
            if piece.places is not None:
                row[:, 5:7] = piece.places
            else:
                row[:, 5], row[:, 7:23] = -1, piece.terms
            row[:, 23:26], row[:, 26] = v["tangent"][:, :3] / 32767, np.where(v["tangent"][:, 3] < 0, -1, 1)
            vertices.append(row)
            if piece.instance < 0 or self.built[piece.instance + 1]:
                for part in piece.parts:
                    if self.opaque[part["material"]] and not part.get("clear"):
                        t = piece.indices[part["start"]:part["start"] + part["count"]].astype(np.int64).reshape(-1, 3)
                        runs.append(t + offset)
                        stuff.append(np.full(len(t), part["material"]))
            offset += len(v)
        self.vertices, runs, stuff = np.concatenate(vertices), np.concatenate(runs), np.concatenate(stuff)
        tri = self.vertices[runs][:, :, :3].astype(float)
        near = ((tri.max(1) > self.low - 1) & (tri.min(1) < self.high + 1)).all(1)
        runs, stuff, tri = runs[near], stuff[near], tri[near]
        n = np.cross(tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0])
        size = np.linalg.norm(n, axis=1)
        good = size > 1e-7
        self.runs, self.stuff, self.tri = runs[good], stuff[good], tri[good]
        self.normal, self.area = n[good] / size[good][:, None], size[good] / 2
        self._measured()
        bits, areas, pairs, many = [], [], [], len(self.tri)
        for lot in _lots(self.tri, self.low, self.high):
            small, who = _split(self.tri[lot], 0.5, self.low, self.high)
            who = lot[who]
            weight = np.linalg.norm(np.cross(small[:, 1] - small[:, 0], small[:, 2] - small[:, 0]), axis=1) / 2
            cells = np.floor(small.mean(1) - self.normal[who] * 0.03).astype(np.int64) - self.low
            ok = self._within(cells)
            each, back = np.unique(self._index(cells[ok]) * many + who[ok], return_inverse=True)
            bits.append(each)
            areas.append(np.bincount(back, weight[ok], len(each)))
            some = []
            for dots in (small[:, 0], small[:, 1], small[:, 2], small.mean(1)):
                cells = np.floor(dots).astype(np.int64) - self.low
                ok = self._within(cells)
                some.append(np.unique(self._index(cells[ok]) * many + who[ok]))
            pairs.append(np.unique(np.concatenate(some)))
        bits, areas, pair = (np.concatenate(v) if v else np.zeros(0, np.int64) for v in (bits, areas, pairs))
        # How much of which triangle lies in which block; what has most of a block comes last.
        order = np.lexsort((areas, bits // max(many, 1)))
        self.bits_cell, self.bits_who, self.bits_area = bits[order] // max(many, 1), bits[order] % max(many, 1), areas[order]
        pair = np.sort(pair)
        self.cell_tri, self.cell_key = pair % max(many, 1), pair // max(many, 1)

    def _measured(self) -> None:
        """How fine each material's picture usually is, in pictures a block, and which triangles have it otherwise."""
        uv = self.vertices[self.runs][:, :, 3:5].astype(float)
        e0, e1 = self.tri[:, 1] - self.tri[:, 0], self.tri[:, 2] - self.tri[:, 0]
        x = e0 / np.linalg.norm(e0, axis=1, keepdims=True)
        y = np.cross(self.normal, x)
        across = np.stack([np.stack([np.einsum("ij,ij->i", e, a) for a in (x, y)], 1) for e in (e0, e1)], 1)
        size = np.linalg.svd(np.linalg.solve(across, uv[:, 1:] - uv[:, :1]), compute_uv=False)
        even = np.sqrt(size[:, 0] * size[:, 1])
        self.fine = np.full(len(self.shaders), 0.2)
        for m in np.unique(self.stuff):
            k = np.nonzero(self.stuff == m)[0]
            k = k[np.argsort(even[k])]
            self.fine[m] = max(even[k][np.searchsorted(np.cumsum(self.area[k]), self.area[k].sum() / 2).clip(0, len(k) - 1)], 1e-3)
        self.edge = (size[:, 0] > FINER * self.fine[self.stuff]) | (size[:, 0] > DRAWN_OUT * np.maximum(size[:, 1], 1e-6))

    def _ruler(self, value: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
        """For each block that something passes through: the value that has most of its surface."""
        key = self.bits_cell * (int(value.max(initial=0)) + 1) + value
        each, back = np.unique(key, return_inverse=True)
        area = np.bincount(back, self.bits_area)
        cell, value = each // (int(value.max(initial=0)) + 1), each % (int(value.max(initial=0)) + 1)
        order = np.lexsort((area, cell))
        last = np.r_[cell[order][1:] != cell[order][:-1], True][:len(order)]
        return cell[order][last], value[order][last]

    # -------------------------------------------------------------- shapes

    def _shapes(self, filled: np.ndarray) -> np.ndarray:
        wild = np.array([bool(s) and s[0] == "rmtr" and any(w in s[1].rpartition("/")[2] for w in GROWN) for s in self.shaders])
        grown = np.zeros(self.size.prod(), bool)
        cell, kind = self._ruler(wild[self.stuff][self.bits_who].astype(np.int64))
        grown[cell[kind > 0]] = True
        meadow = np.zeros(self.size.prod(), bool)
        cell, kind = self._ruler((self.normal[:, 1] > 0.6)[self.bits_who].astype(np.int64))
        meadow[cell[kind > 0]] = True
        # Nothing is to be found out of a whole block without a surface in it.
        near = np.zeros(self.size.prod(), bool)
        near[self.bits_cell] = True
        plain = (filled == ALL) & ~near.reshape(self.size)
        key = np.nonzero(((filled != 0) & ~plain).reshape(-1))[0]
        cells, bits = np.stack(np.unravel_index(key, self.size), 1), filled.reshape(-1)[key]
        form, wrong = np.zeros(len(bits), int), np.zeros(len(bits), int)
        for which, cost in ((grown[key] & ~meadow[key], WILD), (grown[key] & meadow[key], MEADOW), (~grown[key], BUILT)):
            form[which], wrong[which] = fit(bits[which], cost)
        steps = form.copy()
        self._slopes(key, bits, grown, form, wrong)
        self._tamed(cells, form, steps, wrong < np.bitwise_count(bits), plain)
        there = wrong < np.bitwise_count(bits)
        out = np.zeros(self.size, np.int32)
        out[plain] = forms.FULL + 1
        out[tuple(cells[there].T)] = form[there] + 1
        self._ramps(filled, grown, out)
        return out

    def _planes(self) -> tuple[np.ndarray, np.ndarray]:
        """How much lies in one plane with each triangle, and that plane's number."""
        off = (self.normal * self.tri[:, 0]).sum(1)
        extent, plane = np.zeros(len(off)), np.zeros(len(off), np.int64)
        for s in (0, 0.5):
            q = np.column_stack([np.floor(self.normal / 0.08 + s), np.floor(off / 0.3 + s)]).astype(np.int64)
            _, group = np.unique(q, axis=0, return_inverse=True)
            group = group.ravel()
            whole = np.bincount(group, self.area)[group]
            better = whole > extent
            extent[better], plane[better] = whole[better], group[better] * 2 + int(s * 2)
        return extent, plane

    def _ramps(self, filled, grown, out) -> None:
        """What one walks up on: even and without a gap from end to end, however thin it was made."""
        extent, plane = self._planes()
        up = self.normal[:, 1]
        use = (up > 0.6) & (up < 0.992) & (extent >= 3.0)
        bit = use[self.bits_who] & ~grown[self.bits_cell]
        who, cell, area = self.bits_who[bit], self.bits_cell[bit], self.bits_area[bit]
        if not len(who):
            return
        column = cell // (self.size[1] * self.size[2]) * self.size[2] + cell % self.size[2]
        # Floors over each other in one column are told apart by the plane they lie in.
        each, back = np.unique(plane[who] * self.size.prod() + column, return_inverse=True)
        cover = np.bincount(back, area * up[who])
        one = np.zeros(len(each), int)
        one[back] = who
        low, high = np.full(plane.max() + 1, 1e9), np.full(plane.max() + 1, -1e9)
        np.minimum.at(low, plane, self.tri[:, :, 1].min(1))
        np.maximum.at(high, plane, self.tri[:, :, 1].max(1))
        order = np.argsort(-cover, kind="stable")
        done: dict[tuple, list] = {}
        count = 0
        for i in order[cover[order] >= 0.35].tolist():
            t = one[i]
            x, z = divmod(int(each[i] % self.size.prod()), int(self.size[2]))
            n = self.normal[t]
            d = float((n * self.tri[t, 0]).sum())
            at = [(d - n[0] * (x + self.low[0] + u) - n[2] * (z + self.low[2] + v)) / n[1] for u, v in ((0, 0), (1, 0), (0, 1), (1, 1))]
            q = [int(round(4 * (min(max(a, low[plane[t]]), high[plane[t]]) - self.low[1]))) for a in at]
            if min(q) == max(q) or any(abs(sum(q) / 4 - o) < 4 for o in done.get((x, z), ())):
                continue
            bottom, top = min(q) // 4, (max(q) + 3) // 4
            if bottom < 0 or top + 1 >= self.size[1]:
                continue
            # A wall that stands on it here is worth more.
            line = (q[0] * (SAMPLES[:, 0] < 0.5) * (SAMPLES[:, 2] < 0.5) + q[1] * (SAMPLES[:, 0] > 0.5) * (SAMPLES[:, 2] < 0.5)
                    + q[2] * (SAMPLES[:, 0] < 0.5) * (SAMPLES[:, 2] > 0.5) + q[3] * (SAMPLES[:, 0] > 0.5) * (SAMPLES[:, 2] > 0.5)) / 4
            above = held = 0
            for y in range(bottom, top + 1):
                bits = int(filled[x, y, z])
                over = SAMPLES[:, 1] + y > line + 0.3
                near = over & (SAMPLES[:, 1] + y < line + 1.3)
                above += int(near.sum())
                held += sum(bits >> int(k) & 1 for k in np.nonzero(near)[0])
            if held > above * 0.4:
                continue
            done.setdefault((x, z), []).append(sum(q) / 4)
            for y in range(bottom, top):
                deep = tuple(min(max(a - 4 * y, 0), 4) for a in q)
                if any(deep):
                    out[x, y, z] = forms.NUMBER["lean", 0, deep] + 1
            count += 1
        self.say("ramps", count, "columns")

    def _slopes(self, key, bits, grown, form, wrong) -> None:
        """Ramps and leaning walls: where one large slanted plane rules a block, the shape its corners make."""
        if not len(self.tri):
            return
        extent, plane = self._planes()
        off = (self.normal * self.tri[:, 0]).sum(1)
        one = np.zeros(plane.max() + 1, int)
        one[plane] = np.arange(len(plane))
        cell, rule = self._ruler(plane[self.bits_who])
        t = one[rule]
        use = (np.abs(self.normal[t]).max(1) < 0.992) & (extent[t] >= 3.0) & ~grown[cell]
        cell, t = cell[use], t[use]
        n, d = self.normal[t], off[t]
        at = np.stack([cell // (self.size[1] * self.size[2]), cell // self.size[2] % self.size[1], cell % self.size[2]], 1) + self.low
        most = np.abs(n).argmax(1)
        ahead = n[np.arange(len(n)), most] > 0
        shape = np.full(len(cell), -1)
        for side, (axis, far, (a, b)) in enumerate(forms.SIDES):
            k = np.nonzero((most == axis) & (ahead == (far == 0)))[0]
            if not len(k):
                continue
            deep = []
            for u, v in ((0, 0), (1, 0), (0, 1), (1, 1)):
                w = (d[k] - n[k][:, a] * (at[k][:, a] + u) - n[k][:, b] * (at[k][:, b] + v)) / n[k][:, axis] - at[k][:, axis]
                deep.append(1 - w if far else w)
            deep = np.array(deep).T
            fine, coarse = np.clip(np.rint(deep * 4), 0, 4).astype(int), np.clip(np.rint(deep * 2) * 2, 0, 4).astype(int)
            for i, x, y in zip(k, fine.tolist(), coarse.tolist()):
                f = forms.NUMBER.get(("lean", side, tuple(x)), -1)
                shape[i] = f if f >= 0 else forms.NUMBER.get(("lean", side, tuple(y)), -1)
        row = np.searchsorted(key, cell).clip(0, max(len(key) - 1, 0))
        ok = (shape >= 0) & (key[row] == cell)
        row, shape = row[ok], shape[ok]
        off_by = np.bitwise_count(bits[row] ^ MASKS[shape]).astype(int)
        take = off_by <= wrong[row] + 12
        form[row[take]], wrong[row[take]] = shape[take], off_by[take]

    def _tamed(self, cells, form, steps, there, plain) -> None:
        """Slopes that do not go on into what is beside them stick out as spikes: those are built in steps instead."""
        rims = np.concatenate([np.zeros((1, 6), np.uint16), forms.rims()])
        grid = np.zeros(self.size + 2, np.int32)
        grid[1:-1, 1:-1, 1:-1][plain] = forms.FULL + 1
        at = tuple((cells + 1).T)
        for _ in range(8):
            grid[at] = np.where(there, form + 1, 0)
            k = np.nonzero(there & (form != steps))[0]
            sloped, stepped = np.zeros(len(k), int), np.zeros(len(k), int)
            for side, (axis, far, _) in enumerate(forms.SIDES):
                to = cells[k] + 1
                to[:, axis] += 1 if far else -1
                other = rims[grid[tuple(to.T)], side ^ 1]
                sloped += np.bitwise_count(rims[form[k] + 1, side] ^ other)
                stepped += np.bitwise_count(rims[steps[k] + 1, side] ^ other)
            spiky = sloped > stepped + SPIKY
            form[k[spiky]] = steps[k[spiky]]
            self.say("spikes", int(spiky.sum()), "of", len(k))
            if not spiky.any():
                return

    def _peel(self) -> None:
        """Takes away what is solid without being seen: walls that only keep players in, and glass."""
        clear = np.array([not o for o in self.opaque])
        near = np.zeros(self.size, bool)
        near.reshape(-1)[self.bits_cell] = True
        for _ in range(BEHIND):
            near = _grown(near)
        # Panes are drawn as they were made and are stood on as they were made.
        pane = np.zeros(self.size.prod(), bool)
        for piece in self.pieces:
            for part in piece.parts:
                shader = self.shaders[part["material"]]
                if clear[part["material"]] and shader and "glass" in shader[1].rpartition("/")[2]:
                    t = piece.indices[part["start"]:part["start"] + part["count"]].astype(np.int64).reshape(-1, 3)
                    small, _ = _split(piece.vertices["position"][t].astype(float) + self.shift, 0.5, self.low, self.high)
                    for off in (-0.1, 0.1):
                        for axis in range(3):
                            c = small.mean(1)
                            c[:, axis] += off
                            c = np.floor(c).astype(np.int64) - self.low
                            pane[self._index(c[self._within(c)])] = True
        pane[self.bits_cell] = False
        self.grid[pane.reshape(self.size)] = 0
        solid = self.grid > 0
        loose = solid & ~near
        out = np.zeros(self.size, bool)
        for axis in range(3):
            for end in (0, -1):
                edge = [slice(None)] * 3
                edge[axis] = end
                out[tuple(edge)] = True
        gone = _joined_to(loose, _grown(~solid | out) & loose)
        self.grid[gone] = 0
        self.behind = gone

    def _boards(self) -> np.ndarray:
        """Where there are floors that no blocks stand for: planks, grates, whatever is too thin."""
        out = np.zeros(self.size, bool)
        for solid, built in zip(self.solids, self.built):
            if not built:
                tri, _, flags = solid.triangles(self.shift)
                normal = np.cross(tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0])
                flat = (np.abs(normal[:, 1]) > 0.7 * np.linalg.norm(normal, axis=1)) & (flags & _INVISIBLE == 0)
                if flat.any():
                    small, _ = _split(tri[flat], 0.5, self.low, self.high)
                    cells = np.floor(small.mean(1)).astype(np.int64) - self.low
                    out[tuple(cells[self._within(cells)].T)] = True
        return out

    def _earth(self) -> None:
        """
        Bungie's hills are only a skin. Whoever digs in them finds earth and rock down to the bottom, but nothing that is
        open and has a floor is filled: rooms under a hill stay rooms.
        """
        soil = np.array([bool(s) and s[0] == "rmtr" for s in self.shaders])
        up = (self.normal[self.bits_who][:, 1] > 0.3) & soil[self.stuff[self.bits_who]]
        top = np.zeros(self.size, bool)
        top.reshape(-1)[self.bits_cell[up]] = True
        self.deep = np.zeros(self.size, bool)
        if top.any(1).sum() < 4000:
            return
        solid = self.grid > 0
        under = np.zeros(self.size, bool)
        under[:, :-1] = np.maximum.accumulate(top[:, ::-1], 1)[:, ::-1][:, 1:]
        floor = np.zeros(self.size, bool)
        floor[:, 1:] = np.maximum.accumulate(solid | self._boards(), 1)[:, :-1]
        free = (self.grid != forms.FULL + 1) & (floor | ~under)
        at = np.floor(self.spots + (0, 0.6, 0)).astype(np.int64) - self.low
        at = at[self._within(at)]
        got = np.zeros(self.size, bool)
        got[tuple(at.T)] = True
        got = _joined_to(free, got & free)
        self.deep = under & ~solid & ~got
        self.grid[self.deep] = forms.FULL + 1
        self.behind = self.behind & ~self.deep

    # -------------------------------------------------------------- faces

    def _seen(self) -> np.ndarray:
        """(block x, y, z from the low corner, shape, face) of everything that shows; the rest goes to ``plain``."""
        padded = np.pad(self.grid, 1)
        # A whole block among whole blocks has nothing to show.
        buried = padded == forms.FULL + 1
        inner = (slice(1, -1),) * 3
        shut = buried[inner].copy()
        for axis in range(3):
            for frm in (slice(None, -2), slice(2, None)):
                shut &= buried[tuple(frm if k == axis else slice(1, -1) for k in range(3))]
        cells = np.argwhere((self.grid > 0) & ~self.deep & ~shut)
        del buried, shut
        form = self.grid[tuple(cells.T)] - 1
        self.open = self._reached()
        air = np.pad(self.open, 1)
        out, plain = [], []
        for j in range(NUMBER.max()):
            has = NUMBER[form] > j
            c, f = cells[has], form[has]
            s = SIDE[f, j]
            keep, open_ = air[tuple((c + 1).T)].copy(), np.ones(len(c), bool)
            flat = s >= 0
            beside = tuple((c[flat] + 1 + STEP[s[flat]]).T)
            other = padded[beside]
            hidden = np.where(other > 0, SIDES[np.maximum(other - 1, 0), OPPOSITE[s[flat]]], np.uint64(0))
            open_[flat] = (COVERS[f[flat], j] & ~hidden) != 0
            keep[flat] = air[beside]
            keep &= open_
            out.append(np.column_stack([c[keep], f[keep], np.full(keep.sum(), j)]))
            bare = open_ & ~keep
            plain.append(np.column_stack([c[bare], f[bare], np.full(bare.sum(), j)]))
        self.plain = np.concatenate(plain)
        return np.concatenate(out)

    def _reached(self) -> np.ndarray:
        """Every place that is open and joined to where somebody can stand."""
        free = (self.grid != forms.FULL + 1) & ~self.behind
        at = np.floor(self.spots + (0, 0.6, 0)).astype(np.int64) - self.low
        at = at[self._within(at)]
        got = np.zeros(self.size, bool)
        got[tuple(at.T)] = True
        return _joined_to(free, got & free)

    # -------------------------------------------------------------- pressing the surfaces on

    def skin(self, take, pages: np.ndarray) -> None:
        """
        Calls ``take(attributes, places, normals, tangents, turns, corners, materials)`` for heaps of flat pieces: the
        attributes are texture place 2, light map place 2 and light 16 of each corner.

        :param pages: the light map unpacked, as for :meth:`light`
        """
        lit, give = self.lit(pages), take

        def take(rows, at, normal, tangent, turn, count, stuff) -> None:
            self._relit(rows, at, normal, count, pages, lit)
            give(rows, at, normal, tangent, turn, count, stuff)

        cell, form, face = self.faces[:, :3] + self.low, self.faces[:, 3], self.faces[:, 4]
        ring = RING[form, face] + cell[:, None]
        count, normal = COUNT[form, face], NORMAL[form, face]
        middle = (ring.sum(1) - ring[:, 3] * (4 - count)[:, None]) / count[:, None]
        a, b = self._pairs(ring, middle, normal)
        self.say("pairs", len(a))
        bare, best, worth = self._bare(ring, count, middle, normal, a, b)
        self.say("bare faces", int(bare.sum()), "without anything near", int((bare & (best < 0)).sum()))
        joined = self._joined(ring, count, normal)
        rect, inverse = joined
        pair = np.unique(inverse[a] * len(self.tri) + b)
        self.say("joined", len(rect[0]), "pairs", len(pair))
        self._press(rect, pair // len(self.tri), pair % len(self.tri), take)
        self._under(ring, count, normal, middle, bare, best, take)
        # And one beneath each, whole, so that nothing ever shows between two of them.
        order = np.lexsort((worth, inverse))
        chosen = order[np.r_[inverse[order][1:] != inverse[order][:-1], True]]
        whole = np.bincount(inverse, bare, len(rect[0])) == 0
        middles = (rect[0].sum(1) - rect[0][:, 3] * (4 - rect[1])[:, None]) / rect[1][:, None]
        self._under(*rect, middles, whole, best[chosen], take)

    def _pairs(self, ring, middle, normal):
        """Which triangles may show on which faces."""
        some = []
        spots = [middle] + [ring[:, i] * 0.8 + middle * 0.2 for i in range(4)] \
            + [(ring[:, i] + ring[:, (i + 1) % 4]) * 0.4 + middle * 0.2 for i in range(4)]
        for off in np.linspace(-REACH, REACH, 6):
            for spot in spots:
                c = np.floor(spot + normal * off).astype(np.int64) - self.low
                ok = self._within(c)
                some.append(np.nonzero(ok)[0] * self.size.prod() + self._index(c[ok]))
            some = [np.unique(np.concatenate(some))]
        face, cell = some[0] // self.size.prod(), some[0] % self.size.prod()
        start = np.searchsorted(self.cell_key, cell)
        many = np.searchsorted(self.cell_key, cell, "right") - start
        row = np.repeat(np.arange(len(face)), many)
        step = np.arange(many.sum()) - np.repeat(np.cumsum(many) - many, many)
        pair = np.unique(face[row] * len(self.tri) + self.cell_tri[start[row] + step])
        a, b = pair // len(self.tri), pair % len(self.tri)
        ok = np.einsum("ij,ij->i", normal[a], self.normal[b]) > FACING
        return a[ok], b[ok]

    def _along(self, faces_normal, b, points):
        """Where lines along the faces' normals through points meet the triangles' planes: shares of the corners, and how far off."""
        n = self.normal[b]
        p0 = self.tri[b]
        d = np.einsum("ij,ij->i", n, faces_normal)
        far = np.einsum("ikj,ij->ik", p0[:, :1] - points, n) / d[:, None]
        on = points + far[:, :, None] * faces_normal[:, None]
        e0, e1 = p0[:, 1] - p0[:, 0], p0[:, 2] - p0[:, 0]
        w = on - p0[:, :1]
        d00, d01, d11 = (np.einsum("ij,ij->i", x, y) for x, y in ((e0, e0), (e0, e1), (e1, e1)))
        w0, w1 = np.einsum("ikj,ij->ik", w, e0), np.einsum("ikj,ij->ik", w, e1)
        det = np.maximum(d00 * d11 - d01 * d01, 1e-12)[:, None]
        s1 = (d11[:, None] * w0 - d01[:, None] * w1) / det
        s2 = (d00[:, None] * w1 - d01[:, None] * w0) / det
        return np.stack([1 - s1 - s2, s1, s2], 2), far

    def _painted(self, faces_normal, b, points):
        """
        Shares of the triangles' corners that say which part of its picture lies at points of a face. A surface that leans
        is turned over into the face about the line where the two meet: pressed straight on, its picture would be squeezed.
        """
        share, far = self._along(faces_normal, b, points)
        n = self.normal[b]
        line = np.cross(faces_normal, n)
        lean = np.linalg.norm(line, axis=1)
        some = np.nonzero(lean > 0.15)[0]
        if not len(some):
            return share
        f, n = faces_normal[some], n[some]
        line = line[some] / lean[some][:, None]
        across, along = np.cross(line, f), np.cross(line, n)
        along *= np.where(np.einsum("ij,ij->i", across, along) < 0, -1.0, 1.0)[:, None]
        away = -far[some] * np.einsum("ij,ij->i", f, n)[:, None] / np.einsum("ij,ij->i", across, n)[:, None]
        turned, _ = self._along(n, b[some], points[some] + away[:, :, None] * (along - across)[:, None])
        share = share.copy()
        share[some] = turned
        return share

    def _bare(self, ring, count, middle, normal, a, b):
        """Faces that no surface covers from edge to edge, and the triangle that comes closest to doing so."""
        inner = [ring[:, i] * 0.985 + middle * 0.015 for i in range(4)] \
            + [(ring[:, i] + ring[:, (i + 1) % 4]) * 0.4925 + middle * 0.015 for i in range(4)]
        points = np.stack([middle, *inner], 1)
        covered = np.zeros((len(ring), points.shape[1]), bool)
        best, worth = np.full(len(ring), -1), np.full(len(ring), -np.inf)
        for i in range(0, len(a), 1 << 18):
            x, y = a[i:i + (1 << 18)], b[i:i + (1 << 18)]
            share, far = self._along(normal[x], y, points[x])
            hit = (share.min(2) > -1e-3) & (np.abs(far) <= REACH)
            np.logical_or.at(covered, x, hit)
            value = hit.sum(1) + 1.0 / (1.0 + np.maximum(-share[:, 0].min(1), 0) + np.abs(far[:, 0])) - 6.0 * self.edge[y]
            order = np.lexsort((value, x))
            last = np.r_[x[order][1:] != x[order][:-1], True][:len(order)]
            k = order[last]
            better = value[k] > worth[x[k]]
            best[x[k][better]], worth[x[k][better]] = y[k][better], value[k][better]
        return ~covered.all(1), best, worth

    def _joined(self, ring, count, normal):
        """Whole square faces side by side in one plane made to one face; and which each went to."""
        axis = np.abs(normal).argmax(1)
        r = np.arange(len(ring))
        low, high = ring.min(1), ring.max(1)
        others = np.array([(1, 2), (0, 2), (0, 1)])[axis]
        whole = (np.abs(normal[r, axis]) > 0.9999) & (count == 4) \
            & (high[r, others[:, 0]] - low[r, others[:, 0]] > 0.999) & (high[r, others[:, 1]] - low[r, others[:, 1]] > 0.999)
        to, out = np.full(len(ring), -1), []
        plane: dict[tuple, dict] = {}
        for i in np.nonzero(whole)[0].tolist():
            k = axis[i]
            u, v = others[i]
            plane.setdefault((k, normal[i, k] > 0, round(low[i, k] * 8)), {})[int(low[i, u]), int(low[i, v])] = i
        for (k, up, at), faces in plane.items():
            left = dict(faces)
            u, v = [(1, 2), (0, 2), (0, 1)][k]
            for start in sorted(faces):
                if start not in left:
                    continue
                x, y = start
                wide = 1
                while wide < JOINED and (x + wide, y) in left:
                    wide += 1
                tall = 1
                while tall < JOINED and all((x + i, y + tall) in left for i in range(wide)):
                    tall += 1
                for i in range(wide):
                    for j in range(tall):
                        to[left.pop((x + i, y + j))] = len(out)
                corners = np.zeros((4, 3))
                corners[:, k] = at / 8
                corners[:, u], corners[:, v] = (x, x + wide, x + wide, x), (y, y, y + tall, y + tall)
                n = np.cross(corners[1] - corners[0], corners[2] - corners[0])
                out.append(corners if (n[k] > 0) == up else corners[::-1])
        rest = np.nonzero(~whole)[0]
        to[rest] = len(out) + np.arange(len(rest))
        first = np.zeros(len(out) + len(rest), int)
        first[to[::-1]] = np.arange(len(ring))[::-1]
        rings = np.concatenate([np.array(out).reshape(-1, 4, 3), ring[rest]])
        return (rings, np.concatenate([np.full(len(out), 4), count[rest]]), normal[first]), to

    def _press(self, rect, a, b, take) -> None:
        ring, _, normal = rect
        e1 = ring[:, 1] - ring[:, 0]
        e1 /= np.linalg.norm(e1, axis=1, keepdims=True)
        e2 = np.cross(normal, e1)
        flat = np.stack([np.einsum("ikj,ij->ik", ring - ring[:, :1], e) for e in (e1, e2)], 2)
        for i in range(0, len(a), 1 << 17):
            x, y = a[i:i + (1 << 17)], b[i:i + (1 << 17)]
            off = self.tri[y] - ring[x][:, :1]
            poly = np.zeros((len(x), 3, 6))
            for k, e in enumerate((e1, e2, normal)):
                poly[:, :, k] = np.einsum("ikj,ij->ik", off, e[x])
            poly[:, :, 3:] = np.eye(3)
            count, ids = np.full(len(x), 3), np.arange(len(x))
            for q in range(4):
                edge = flat[x[ids], (q + 1) % 4] - flat[x[ids], q]
                poly, count = _clip(poly, count, flat[x[ids], q], np.stack([-edge[:, 1], edge[:, 0]], 1))
                left = count >= 3
                poly, count, ids = poly[left], count[left], ids[left]
            if not len(ids):
                continue
            on = np.arange(poly.shape[1])[None] < count[:, None]
            u, v = np.where(on, poly[:, :, 0], poly[:, :1, 0]), np.where(on, poly[:, :, 1], poly[:, :1, 1])
            area = np.abs((u * np.roll(v, -1, 1) - np.roll(u, -1, 1) * v).sum(1)) / 2
            deep = np.where(on, poly[:, :, 2], 0).sum(1) / count
            ok = (area > 4e-4) & (np.abs(deep) <= REACH)
            poly, count, x, y, deep = poly[ok], count[ok], x[ids[ok]], y[ids[ok]], deep[ok]
            # Where two lie over each other the outer one shows, unless it is far out.
            score = np.where(np.abs(deep) < 0.3, 1.0 + deep, 1.0 - np.abs(deep))
            lift = 0.002 + 0.003 * np.clip(score / 1.3, 0, 1)
            # Each wider than it is by a little more than it is lifted, or light shines through where they meet round an edge.
            poly[:, :, :2] = _wider(poly[:, :, :2], count, 0.006)
            on = ring[x][:, :1] + poly[:, :, :1] * e1[x][:, None] + poly[:, :, 1:2] * e2[x][:, None]
            corners = self.vertices[self.runs[y]][:, :, 3:]
            rows = np.einsum("ikc,icd->ikd", poly[:, :, 3:], corners)
            rows[:, :, :2] = np.einsum("ikc,icd->ikd", self._painted(normal[x], y, on), corners[:, :, :2])
            self._hand(on + (normal[x] * lift[:, None])[:, None], normal[x], rows, count, y, take)

    def _under(self, ring, count, normal, middle, bare, best, take) -> None:
        """What shows between and beside them: the nearest surface, carried on."""
        best = np.where((best >= 0) & (np.einsum("ij,ij->i", normal, self.normal[best]) > CARRIED) & ~self.edge[best], best, -1)
        a = np.nonzero(bare & (best >= 0))[0]
        b = best[a]
        share, _ = self._along(normal[a], b, ring[a])
        rows = self.vertices[self.runs[b]][:, :, 3:]
        carried = np.einsum("ikc,icd->ikd", share, rows)
        held = np.clip(share, 0.02, 1)
        held /= held.sum(2, keepdims=True)
        carried[:, :, :2] = np.einsum("ikc,icd->ikd", self._painted(normal[a], b, ring[a]), rows[:, :, :2])
        # Light is never carried past the surface it was made for.
        carried[:, :, 2:20] = np.einsum("ikc,icd->ikd", held, rows)[:, :, 2:20]
        self._hand(ring[a] + normal[a][:, None] * 0.001 + (ring[a] - middle[a][:, None]) * 0.003, normal[a], carried, count[a], b, take)
        a = np.nonzero(bare & (best < 0))[0]
        if not len(a):
            return
        c = np.clip(np.floor(middle[a] + normal[a] * 0.1).astype(np.int64) - self.low, 0, self.size - 1)
        b = np.full(len(a), -1)
        # First of all something that faces the same way: it stands in the same light, and is most likely the same wall.
        axis = np.abs(normal[a]).argmax(1)
        way = axis * 2 + (normal[a][np.arange(len(a)), axis] > 0)
        for side in (*range(6), None):
            ask = np.nonzero((b < 0) & (True if side is None else way == side))[0]
            if not len(ask):
                continue
            on = np.ones(len(self.bits_who), bool) if side is None else self.normal[self.bits_who][:, side // 2] * (side % 2 * 2 - 1) > 0.6
            near = np.full(self.size, -1, np.int32)
            near.reshape(-1)[self.bits_cell[on]] = self.bits_who[on]
            _spread(near, 6)
            b[ask] = near[tuple(c[ask].T)]
        above = self._above(middle[a], normal[a], c)
        b = np.where(above >= 0, above, b)
        held = b >= 0
        a, b = a[held], b[held]
        rows = self.vertices[self.runs[b]][:, :, 3:]
        fine = self.fine[self.stuff[b]]
        some = np.repeat(rows.mean(1)[:, None], 4, 1)
        n = np.abs(normal[a])
        some[:, :, 0] = np.where((n[:, 0] > 0.7)[:, None], ring[a][:, :, 2], ring[a][:, :, 0]) * fine[:, None]
        some[:, :, 1] = np.where((n[:, 1] > 0.7)[:, None], ring[a][:, :, 2], -ring[a][:, :, 1]) * fine[:, None]
        # Ground is painted as a whole: elsewhere on its picture it would be something else.
        own = np.array([bool(x) and x[0] == "rmtr" for x in self.shaders])[self.stuff[b]]
        some[own, :, :2] += (rows.mean(1)[:, None, :2] - some[:, :, :2].mean(1, keepdims=True))[own]
        # Where it was taken from it may be dark, or in the sun: its light is that of all that faces this way about it.
        some[:, :, 2:20] = NEW
        # Not so a step in the sand: there is none in Bungie's dune, so it lies in the light of the dune and hardly shows.
        k = np.nonzero(own & (above[held] >= 0))[0]
        share = np.clip(self._along(self.normal[b[k]], b[k], ring[a[k]])[0], 0.02, 1)
        there = np.einsum("ikc,icd->ikd", share / share.sum(2, keepdims=True), rows[k])
        some[k, :, 2:20] = there[:, :, 2:20]
        some[k, :, :2] += (there.mean(1) - rows[k].mean(1))[:, None, :2]
        shown = normal[a].copy()
        shown[k] = shown[k] * 0.4 + self.normal[b[k]] * 0.9
        shown /= np.linalg.norm(shown, axis=1, keepdims=True)
        self._hand(ring[a] + normal[a][:, None] * 0.001 + (ring[a] - middle[a][:, None]) * 0.003, normal[a], some, count[a], b, take, shown)

    def _above(self, middle, normal, front) -> np.ndarray:
        """
        What lies on top of the blocks whose sides these are, -1 for none: a step in the sand is sand. Grass stays on top;
        its steps show the earth and rock about them.

        :param front: the place before each of them
        """
        grass = np.array([bool(s) and any(w in s[1].rpartition("/")[2] for w in ("ground", "grass")) for s in self.shaders])
        some = (self.normal[self.bits_who][:, 1] > 0.6) & ~grass[self.stuff[self.bits_who]]
        top = np.full(self.size, -1, np.int64)
        top.reshape(-1)[self.bits_cell[some]] = self.bits_who[some]
        out = np.full(len(middle), -1, np.int64)
        side = np.abs(normal[:, 1]) < 0.3
        for up in (0, 1):
            c = np.clip(np.floor(middle - normal * 0.1).astype(np.int64) + (0, up, 0) - self.low, 0, self.size - 1)
            out = np.where((out < 0) & side, top[tuple(c.T)], out)
        # On a steep dune the sand may lie a block off; where there is a wall about, it is a piece of that instead.
        soil = np.array([bool(x) and x[0] == "rmtr" for x in self.shaders])[self.stuff[self.bits_who]]
        wall = np.zeros(self.size, bool)
        wall.reshape(-1)[self.bits_cell[np.abs(self.normal[self.bits_who][:, 1]) < 0.5]] = True
        wall = ndimage.binary_dilation(wall, iterations=2)
        top = np.full(self.size, -1, np.int32)
        top.reshape(-1)[self.bits_cell[some & soil]] = self.bits_who[some & soil]
        _spread(top, 2)
        at = tuple(front.T)
        return np.where((out < 0) & side & ~wall[at], top[at], out)

    def _hand(self, at, normal, rows, count, b, take, shown=None) -> None:
        """:param shown: which way they look to the light, if it is not the way they lie"""
        t = rows[:, :, 20:23]
        t = t - np.einsum("ikj,ij->ik", t, normal)[:, :, None] * normal[:, None]
        size = np.linalg.norm(t, axis=2, keepdims=True)
        other = np.cross(normal, (0.3, 1.0, 0.2))
        other /= np.linalg.norm(other, axis=1, keepdims=True)
        t = np.where(size > 1e-3, t / np.maximum(size, 1e-9), other[:, None])
        # Slopes only come near the way Bungie's lie: they take the light as those do, or every one would shine its own way.
        slanted = (np.abs(normal).max(1) < 0.97) & (np.einsum("ij,ij->i", normal, self.normal[b]) > 0.5)
        normal = np.where(slanted[:, None], self.normal[b], normal if shown is None else shown)
        take(rows[:, :, :20], at, normal, t, np.where(rows[:, 0, 23] < 0, -1, 1), count, self.stuff[b])

    @staticmethod
    def _relit(rows, at, normal, count, pages, lit) -> None:
        """
        Gives light to what has none of its own: what is new, and what lay in the dark behind something and now shows. No
        shadow is ever that dark.
        """
        n = at.shape[1]
        on = (np.arange(n)[None] < count[:, None])[:, :, None] / count[:, None, None]
        around = lit((at * on).sum(1) + normal * 0.1, normal)[0][:, :3].sum(1)
        spot = (rows[:, :, 2:4] * on).sum(1)
        high, wide = pages.shape[:2]
        own = pages[np.clip((spot[:, 1] * high).astype(int), 0, high - 1), np.clip((spot[:, 0] * wide).astype(int), 0, wide - 1), :3].sum(1)
        new = np.nonzero((spot[:, 0] < NEW + 0.5) | (spot[:, 0] > -0.5) & (own < DARK * around))[0]
        rows[new, :, 2:4] = -1
        rows[new, :, 4:20] = lit((at[new] + normal[new][:, None] * 0.1).reshape(-1, 3), np.repeat(normal[new], n, 0))[0].reshape(-1, n, 16)

    # -------------------------------------------------------------- light for whoever moves about in it

    def _strewn(self, pages: np.ndarray):
        """Spots all over the surfaces, in lots: where, on which triangle, how much of it they stand for and the light there."""
        for lot in _lots(self.tri, self.low, self.high):
            yield self._strewn_of(lot, pages)

    def _strewn_of(self, lot: np.ndarray, pages: np.ndarray):
        small, who = _split(self.tri[lot], 0.9, self.low, self.high)
        who = lot[who]
        spot = small.mean(1)
        area = np.linalg.norm(np.cross(small[:, 1] - small[:, 0], small[:, 2] - small[:, 0]), axis=1) / 2
        rows = self.vertices[self.runs[who]][:, :, 3:]
        tri = self.tri[who]
        # Where in its triangle each bit lies.
        e0, e1, w = tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0], spot - tri[:, 0]
        d00, d01, d11 = (np.einsum("ij,ij->i", a, b) for a, b in ((e0, e0), (e0, e1), (e1, e1)))
        w0, w1 = np.einsum("ij,ij->i", w, e0), np.einsum("ij,ij->i", w, e1)
        det = np.maximum(d00 * d11 - d01 * d01, 1e-12)
        s1, s2 = (d11 * w0 - d01 * w1) / det, (d00 * w1 - d01 * w0) / det
        flat = np.einsum("ic,icd->id", np.stack([1 - s1 - s2, s1, s2], 1), rows)
        terms = flat[:, 4:20].copy()
        mapped = flat[:, 2] > -0.5
        high, wide = pages.shape[:2]
        x = np.clip((flat[mapped, 2] * wide).astype(int), 0, wide - 1)
        y = np.clip((flat[mapped, 3] * high).astype(int), 0, high - 1)
        terms[mapped] = pages[y, x]
        return spot, who, area, terms

    def lit(self, pages: np.ndarray):
        """Tells what falls on something at a place that faces some way, by the surfaces there that face that way, and whether any are right there."""
        if self._lit is not None:
            return self._lit
        def side(n: np.ndarray) -> np.ndarray:
            axis = np.abs(n).argmax(1)
            return axis * 2 + (n[np.arange(len(n)), axis] > 0)

        grid = self.size + 4

        def key(cell: np.ndarray, way: np.ndarray) -> np.ndarray:
            c = np.clip(cell - self.low + 2, 0, grid - 1)
            return ((c[:, 0] * grid[1] + c[:, 1]) * grid[2] + c[:, 2]) * 6 + way

        lot_keys, lot_weights, lot_totals = [], [], []
        for spot, who, area, terms in self._strewn(pages):
            own, back = np.unique(key(np.floor(spot).astype(np.int64), side(self.normal[who])), return_inverse=True)
            lot_keys.append(own)
            lot_weights.append(np.bincount(back, area))
            lot_totals.append(np.stack([np.bincount(back, area * terms[:, k]) for k in range(16)], 1))
        if lot_keys:
            known, both = np.unique(np.concatenate(lot_keys), return_inverse=True)
            weight = np.bincount(both, np.concatenate(lot_weights), len(known))
            stacked = np.concatenate(lot_totals)
            total = np.stack([np.bincount(both, stacked[:, k], len(known)) for k in range(16)], 1)
        else:
            known, weight, total = np.zeros(0, np.int64), np.zeros(0), np.zeros((0, 16))
        middle = total.sum(0) / max(weight.sum(), 1e-9)

        def at(points: np.ndarray, normal: np.ndarray) -> np.ndarray:
            sums, much = np.zeros((len(points), 16)), np.zeros(len(points))
            if not len(known):
                return sums, much > 0
            way = side(normal)
            for reach in (1, 2, 4):
                bare = much < 1e-9
                for off in itertools.product((-0.5, 0.5), repeat=3):
                    c = np.floor(points + np.array(off) * reach)
                    share = np.maximum(1 - np.abs(points - c - 0.5) / reach, 0.02).prod(1)
                    k = key(c.astype(np.int64), way)
                    i = np.searchsorted(known, k).clip(0, len(known) - 1)
                    share = share * (known[i] == k) * bare
                    sums, much = sums + total[i] * share[:, None], much + weight[i] * share
                if reach == 1:
                    right_there = much > 1e-9
            return np.where(much[:, None] > 1e-9, sums / np.maximum(much, 1e-9)[:, None], middle), right_there

        self._lit = at
        return at

    def fills(self, points: np.ndarray) -> np.ndarray:
        """Which points lie inside of a block."""
        cell = np.floor(points).astype(np.int64)
        ok = self._within(cell - self.low)
        form = np.zeros(len(points), np.int64)
        form[ok] = self.grid[tuple((cell[ok] - self.low).T)]
        out = np.zeros(len(points), bool)
        out[form == forms.FULL + 1] = True
        some = np.nonzero((form > 0) & (form != forms.FULL + 1))[0]
        for f in np.unique(form[some]):
            k = some[form[some] == f]
            out[k] = forms.inside(forms.FORMS[f - 1], points[k] - cell[k])
        return out

    def light(self, pages: np.ndarray, step: int = STRIDE) -> np.ndarray:
        """
        What falls on somebody in each place of ``step`` blocks: the middle of what lies on the surfaces around it, 16
        numbers as ``maps.py`` names them; by height, then z, then x.

        :param pages: the light map unpacked, height x width x 16
        """
        size = (self.size + step - 1) // step
        total, weight = np.zeros((size.prod(), 16), np.float32), np.zeros(size.prod())
        for spot, who, area, terms in self._strewn(pages):
            for off, share in ((0.4, 1.0), (1.6, 0.5)):
                c = (np.floor(spot + self.normal[who] * off).astype(np.int64) - self.low) // step
                ok = _in(c, 0, size)
                # Floors count most: that is where people stand.
                much = area[ok] * share * (1.0 + 2.0 * np.maximum(self.normal[who][ok, 1], 0))
                key, back = np.unique((c[ok, 1] * size[2] + c[ok, 2]) * size[0] + c[ok, 0], return_inverse=True)
                weight[key] += np.bincount(back, much, len(key))
                total[key] += np.stack([np.bincount(back, much * terms[ok, k], len(key)) for k in range(16)], 1)
        # Out into the open, thinner with every step so that what is near always wins.
        line, layer = int(size[0]), int(size[0] * size[2])
        for _ in range(10):
            bare = weight < 1e-3
            there = np.nonzero(weight > 0)[0]
            row, column = there % layer // line, there % line
            to = [there[bare[there]]]
            for free, step in ((there < len(weight) - layer, layer), (there >= layer, -layer), (row < size[2] - 1, line), (row > 0, -line),
                               (column < line - 1, 1), (column > 0, -1)):
                some = there[free] + step
                to.append(some[bare[some]])
            to = np.unique(np.concatenate(to))
            t, w = total[to] * 0.1, weight[to] * 0.1
            row, column = to % layer // line, to % line
            for free, step in ((to >= layer, -layer), (to < len(weight) - layer, layer), (row > 0, -line), (row < size[2] - 1, line),
                               (column > 0, -1), (column < line - 1, 1)):
                frm = to[free] + step
                t[free] += total[frm] * 0.1
                w[free] += weight[frm] * 0.1
            total[to], weight[to] = t, w
        middle = total.sum(0) / max(weight.sum(), 1e-9)
        some = weight > 1e-9
        total[some] /= weight[some][:, None]
        total[~some] = middle
        return total.reshape(size[1], size[2], size[0], 16)

    # -------------------------------------------------------------- the blocks themselves

    def holding(self, points: np.ndarray) -> list[int]:
        """The blocks something of Bungie's hangs on, by their number: x fastest, then z, then y."""
        some = points[::max(1, len(points) // 400)].astype(float)
        found: dict[int, int] = {}
        for off in np.array([(0, 0, 0), *STEP * 0.35]):
            c = np.floor(some + off).astype(np.int64) - self.low
            c = c[self._within(c)]
            c = c[self.grid[tuple(c.T)] > 0]
            for x, y, z in c.tolist():
                at = (y * int(self.size[2]) + z) * int(self.size[0]) + x
                found[at] = found.get(at, 0) + 1
        return sorted(found, key=lambda k: -found[k])[:12]

    def cells(self, stuff_of) -> np.ndarray:
        """0 for air, or 1 + block * (number of shapes) + shape, for every place of the box."""
        kinds = np.array([self.blocks.of(s[1], stuff_of(i)) if s else 0 for i, s in enumerate(self.shaders)], np.int64)
        kind = np.full(self.size, -1, np.int32)
        cell, value = self._ruler(kinds[self.stuff][self.bits_who])
        kind.reshape(-1)[cell] = value
        _spread(kind, 24, self.grid > 0)
        common = np.bincount(value).argmax() if len(value) else 0
        kind[kind < 0] = common
        if self.deep.any():
            own = np.where(self.deep, -1, kind)
            for _ in range(3):
                own[:, :-1] = np.where((own[:, :-1] < 0) & (self.grid[:, 1:] > 0), own[:, 1:], own[:, :-1])
            kind = np.where(self.deep, np.where(own < 0, self.blocks.number["valley_rock"], own), kind)
        return np.where(self.grid > 0, 1 + kind * FORMS + self.grid - 1, 0).astype(np.uint16)


def _wider(flat, count, by):
    """Many flat shapes with every edge moved outwards."""
    index = np.arange(flat.shape[1])[None]
    row = np.arange(len(flat))[:, None]
    after = np.where(index + 1 < count[:, None], index + 1, 0)
    before = np.where(index > 0, index - 1, count[:, None] - 1)
    on = (index < count[:, None])[:, :, None]
    ahead, behind = flat[row, after] - flat, flat - flat[row, before]
    # An edge of no length takes the way of the one beside it.
    size_a, size_b = np.linalg.norm(ahead, axis=2, keepdims=True), np.linalg.norm(behind, axis=2, keepdims=True)
    a, b = ahead / np.maximum(size_a, 1e-9), behind / np.maximum(size_b, 1e-9)
    a, b = np.where(size_a < 1e-6, b, a), np.where(size_b < 1e-6, a, b)
    area = (np.where(on, flat[:, :, :1] * flat[row, after][:, :, 1:] - flat[row, after][:, :, :1] * flat[:, :, 1:], 0)).sum(1)
    turn = np.where(area > 0, 1.0, -1.0)[:, None]
    out = np.concatenate([a[:, :, 1:] + b[:, :, 1:], -a[:, :, :1] - b[:, :, :1]], 2) * turn
    far = np.maximum(1 + (a * b).sum(2, keepdims=True), 0.12)
    return np.where(on, flat + out / far * by, flat)


def _clip(poly, count, at, inward):
    """Cuts many flat shapes, each along its own line; keeps the side the line's normal looks to."""
    return _cut(poly, count, np.einsum("ikj,ij->ik", poly[:, :, :2] - at[:, None], inward))


def _cut(poly, count, away):
    """Keeps what of many flat shapes lies where ``away`` is not below zero."""
    n, most, width = poly.shape
    index = np.arange(most)[None]
    there = index < count[:, None]
    after = np.where(index + 1 < count[:, None], index + 1, 0)
    row = np.arange(n)[:, None]
    other, beyond = poly[row, after], away[row, after]
    keep, cross = there & (away >= -1e-7), there & ((away >= -1e-7) != (beyond >= -1e-7))
    t = np.where(cross, away / np.where(np.abs(away - beyond) < 1e-12, 1, away - beyond), 0)
    between = poly + (other - poly) * np.clip(t, 0, 1)[:, :, None]
    every = np.stack([poly, between], 2).reshape(n, 2 * most, width)
    ok = np.stack([keep, cross], 2).reshape(n, 2 * most)
    order = np.argsort(~ok, axis=1, kind="stable")
    left = ok.sum(1)
    return every[row, order[:, :max(int(left.max(initial=0)), 1)]], left


def _grown(a: np.ndarray) -> np.ndarray:
    out = a.copy()
    out[1:] |= a[:-1]
    out[:-1] |= a[1:]
    out[:, 1:] |= a[:, :-1]
    out[:, :-1] |= a[:, 1:]
    out[:, :, 1:] |= a[:, :, :-1]
    out[:, :, :-1] |= a[:, :, 1:]
    return out


def _joined_to(free: np.ndarray, seeds: np.ndarray) -> np.ndarray:
    """All of ``free`` that can be got to from the seeds, from block to block."""
    lots, count = ndimage.label(free)
    take = np.zeros(count + 1, bool)
    take[lots[seeds]] = True
    take[0] = False
    return take[lots]


def _spread(a: np.ndarray, steps: int, wanted: np.ndarray | None = None) -> None:
    """Numbers move on into places that have none (below zero), a block with each step; no further than until all that are wanted have one."""
    flat = a.reshape(-1)
    line, layer = a.shape[2], a.shape[1] * a.shape[2]
    front = np.nonzero(flat >= 0)[0]
    left = int(((flat < 0) & wanted.reshape(-1)).sum()) if wanted is not None else 1
    for _ in range(steps):
        if not len(front) or not left:
            return
        row, column = front % layer // line, front % line
        new = []
        for free, step in ((front < len(flat) - layer, layer), (front >= layer, -layer), (row < a.shape[1] - 1, line), (row > 0, -line),
                           (column < line - 1, 1), (column > 0, -1)):
            frm = front[free]
            to = frm + step
            bare = flat[to] < 0
            flat[to[bare]] = flat[frm[bare]]
            new.append(to[bare])
        front = np.concatenate(new)
        if wanted is not None:
            left -= int(wanted.reshape(-1)[front].sum())


def within(rows: np.ndarray, low, high) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """The same of what lies inside of it."""
    poly, count, who = rows, np.full(len(rows), 3), np.arange(len(rows))
    for axis in range(3):
        for edge, sign in ((low[axis], 1.0), (high[axis], -1.0)):
            if len(poly):
                poly, n = _cut(poly, count, (poly[:, :, axis] - edge) * sign)
                some = n >= 3
                poly, count, who = poly[some], n[some], who[some]
    return poly, count, who


def outside(rows: np.ndarray, low, high) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    """What of triangles (their first three numbers are their place) lies outside a box: shapes, corners, whose they are."""
    poly, count, who = rows, np.full(len(rows), 3), np.arange(len(rows))
    done = []
    for axis in range(3):
        for edge, sign in ((low[axis], 1.0), (high[axis], -1.0)):
            if not len(poly):
                break
            away = (poly[:, :, axis] - edge) * sign
            beyond, n = _cut(poly, count, -away)
            some = n >= 3
            done.append((beyond[some], n[some], who[some]))
            poly, n = _cut(poly, count, away)
            some = n >= 3
            poly, count, who = poly[some], n[some], who[some]
    wide = max((d[0].shape[1] for d in done if len(d[0])), default=3)
    out = [np.pad(d[0], ((0, 0), (0, wide - d[0].shape[1]), (0, 0))) if len(d[0]) else np.zeros((0, wide, rows.shape[2])) for d in done]
    return np.concatenate(out), np.concatenate([d[1] for d in done]), np.concatenate([d[2] for d in done])
