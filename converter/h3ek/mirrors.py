"""What Halo's metal mirrors: the pictures all around that were taken at some places of a level.

``maps/<name>.mirror``::

    "HMIR" u32 header length, header (json), pictures, nearest

Every picture is folded onto a square (an octahedron laid flat, up in its middle) with a rim that shows what lies beyond
its edges, and all of them lie on one sheet; the sheet comes in ``levels``, each half as large and as blurred as the one
before. A spot is three small floats in 32 bits: its light over the middle light of the picture, which is how the kit
keeps them. ``nearest`` names the four pictures taken nearest to each cell of the level, by height, then z, then x.
"""
from __future__ import annotations

import json
import struct

import numpy as np

from converter.h3ek import bitmaps, packed, space

#: How wide a picture is on the sheet and how wide its rim, how many levels there are.
TILE, RIM, LEVELS = 256, 8, 3
ACROSS = 8
#: Blocks a cell of ``nearest`` is wide.
CELL = 4
#: Somewhere above or below counts as farther away than it is: there are floors between.
TALL = 1.6


def unfold(at: np.ndarray) -> np.ndarray:
    """Which way a spot of the square (0 to 1 each way) looks, in the game's axes; spots of the rim look over the edge."""
    p = at * 2 - 1
    # Over an edge the square goes on as itself turned by half a circle around the middle of that edge.
    for a, b in ((0, 1), (1, 0)):
        over = np.abs(p[..., a]) > 1
        p[..., b] = np.where(over, -p[..., b], p[..., b])
        p[..., a] = np.where(over, np.sign(p[..., a]) * 2 - p[..., a], p[..., a])
    x, z = p[..., 0], p[..., 1]
    y = 1 - np.abs(x) - np.abs(z)
    low = y < 0
    x, z = np.where(low, (1 - np.abs(z)) * np.where(x >= 0, 1, -1), x), np.where(low, (1 - np.abs(x)) * np.where(z >= 0, 1, -1), z)
    way = np.stack([x, y, z], -1)
    return way / np.linalg.norm(way, axis=-1, keepdims=True)


def seen(sides: np.ndarray, way: np.ndarray) -> np.ndarray:
    """What a cube of six sides (6 x n x n x 3) shows along ways given in the game's axes, smoothly."""
    halo = way @ space.AXES
    c = np.stack([halo[..., 0], -halo[..., 1], halo[..., 2]], -1)
    big = np.abs(c).argmax(-1)
    much = np.take_along_axis(np.abs(c), big[..., None], -1)[..., 0]
    ahead = np.take_along_axis(c, big[..., None], -1)[..., 0] >= 0
    x, y, z = c[..., 0], c[..., 1], c[..., 2]
    side = big * 2 + ~ahead
    u = np.choose(side, [-z, z, x, x, x, -x]) / much
    v = np.choose(side, [-y, -y, z, -z, -y, -y]) / much
    n = sides.shape[1]
    s, t = np.clip((u * 0.5 + 0.5) * n - 0.5, 0, n - 1), np.clip((v * 0.5 + 0.5) * n - 0.5, 0, n - 1)
    i, j = np.minimum(s.astype(int), n - 2), np.minimum(t.astype(int), n - 2)
    a, b = (s - i)[..., None], (t - j)[..., None]
    return (sides[side, j, i] * (1 - a) + sides[side, j, i + 1] * a) * (1 - b) + (sides[side, j + 1, i] * (1 - a) + sides[side, j + 1, i + 1] * a) * b


def _packed(light: np.ndarray) -> np.ndarray:
    """Red and green as floats of 11 bits, blue of 10."""
    half = np.clip(light, 0, 60000).astype("<f2").view("<u2").astype(np.uint32)
    return (half[..., 0] >> 4 | half[..., 1] >> 4 << 11 | half[..., 2] >> 5 << 22).astype("<u4")


def _sides(image: dict) -> np.ndarray:
    out = np.stack([np.asarray(bitmaps.decode(image, i), float) for i in range(6)]) / 255
    return out[..., :3] ** 2.2 * out[..., 3:] * 256


def write(kit, ref, places: np.ndarray, shift: np.ndarray, low: np.ndarray, size: np.ndarray, cell: int = CELL) -> bytes | None:
    """
    The file of a level whose blocks lie in the box named; None when no pictures were taken in it.

    :param ref: its pictures
    :param places: where they were taken, before it was moved
    """
    if not ref or f"tags/{ref.path}.bitmap" not in kit.entries:
        return None
    pictures = bitmaps.images(bitmaps.convert(kit.read(f"tags/{ref.path}.bitmap")))
    places = places + shift
    count = min(len(pictures), len(places))
    places = places[:count]
    rows = -(-count // ACROSS)
    # Decode each cubemap once and progressively box-filter across mip levels instead of decoding 3x.
    decoded = [_sides(pictures[i]) for i in range(count)]
    sheets = []
    for level in range(LEVELS):
        tile, rim = TILE >> level, RIM >> level
        spots = (np.arange(tile * 2) + 0.5) / 2 - rim
        x, z = np.meshgrid(spots / (tile - 2 * rim), spots / (tile - 2 * rim))
        way = unfold(np.stack([x, z], -1))
        sheet = np.zeros((rows * tile, ACROSS * tile, 3))
        for i in range(count):
            if level > 0:
                s = decoded[i]
                decoded[i] = (s[:, ::2, ::2] + s[:, 1::2, ::2] + s[:, ::2, 1::2] + s[:, 1::2, 1::2]) / 4
            shown = seen(decoded[i], way)
            shown = (shown[::2, ::2] + shown[1::2, ::2] + shown[::2, 1::2] + shown[1::2, 1::2]) / 4
            r, c = divmod(i, ACROSS)
            sheet[r * tile:(r + 1) * tile, c * tile:(c + 1) * tile] = shown
        sheets.append(_packed(sheet).reshape(-1))
    cells = -(-size // cell)
    y, z, x = np.meshgrid(*(np.arange(cells[a]) for a in (1, 2, 0)), indexing="ij")
    middle = np.stack([x, y, z], -1).reshape(-1, 3) * cell + cell / 2 + low
    nearest = np.zeros((len(middle), 4), np.uint8)
    k = min(4, count)
    for i in range(0, len(middle), 65536):
        off = middle[i:i + 65536, None] - places[None]
        off[..., 1] *= TALL
        dist = (off ** 2).sum(2)
        if count > 4:
            part = np.argpartition(dist, k - 1, axis=1)[:, :k]
            row_idx = np.arange(len(dist))[:, None]
            order = part[row_idx, np.argsort(dist[row_idx, part], axis=1)]
        else:
            order = np.argsort(dist, axis=1)[:, :k]
        nearest[i:i + 65536, :k] = order
        nearest[i:i + 65536, k:] = order[:, -1:]
    header = {"places": places.round(3).tolist(), "tile": TILE, "rim": RIM, "levels": LEVELS, "across": ACROSS, "rows": rows,
              "low": low.tolist(), "cells": cells.tolist(), "cell": cell, "tall": TALL}
    text = json.dumps(header, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    return b"HMI2" + struct.pack("<I", len(text)) + text + packed.rows(np.concatenate(sheets)) + packed.rows(nearest)
