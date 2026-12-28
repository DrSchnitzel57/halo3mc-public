"""Rows of numbers by the million, made small. ``client/model/Packed`` reads them.

The first bytes of all rows come first, then all second ones and so on, as those are alike: u32 how long, zlib. Places
and texture coordinates are whole numbers of small steps rather than floats, and rows of corners say how far each is
from the one before.
"""
from __future__ import annotations

import struct
import zlib

import numpy as np

#: Steps in a block, and in a texture's width.
PLACE, PICTURE = 1024, 8192
NOTHING = struct.pack("<I", 0)


def rows(some: np.ndarray) -> bytes:
    """Rows of any type, or of a structure."""
    some = np.ascontiguousarray(some)
    if not len(some):
        return NOTHING
    data = zlib.compress(np.frombuffer(some.tobytes(), np.uint8).reshape(len(some), -1).T.tobytes(), 3)
    return struct.pack("<I", len(data)) + data


def corners(indices: np.ndarray) -> bytes:
    return rows(np.diff(indices.astype("<i4").reshape(-1), prepend=np.int32(0)).astype("<i4").reshape(-1, 1))


def steps(vertices: np.ndarray, **fields: int) -> np.ndarray:
    """Structures with some of their floats as steps instead."""
    out = np.zeros(len(vertices), [(n, "<i4" if n in fields else vertices.dtype[n].base, vertices.dtype[n].shape) for n in vertices.dtype.names])
    for n in vertices.dtype.names:
        out[n] = np.rint(vertices[n].astype(float) * fields[n]) if n in fields else vertices[n]
    return out


def coarse(some: np.ndarray, bits: int) -> np.ndarray:
    """Whole numbers of 16 bits without their last few."""
    step = 1 << bits
    out = np.empty_like(some)
    for i in range(0, len(some), 1 << 18):
        out[i:i + (1 << 18)] = np.clip(np.rint(some[i:i + (1 << 18)].astype(float) / step) * step,
                                       np.iinfo(some.dtype).min // step * step, np.iinfo(some.dtype).max // step * step)
    return out
