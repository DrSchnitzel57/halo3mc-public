"""Halo space to Minecraft model space, and bind-pose math for kit models.

Halo is x forward, y left, z up in world units. The mod's models are x right, y up, -z forward in
blocks, with 1 world unit = 3.048 blocks (the scale every existing model, speed and range uses).
"""
from __future__ import annotations

import numpy as np

WU_TO_BLOCKS = 3.048
#: Rows map a Halo vector onto Minecraft model axes.
AXES = np.array([[0.0, -1.0, 0.0], [0.0, 0.0, 1.0], [-1.0, 0.0, 0.0]])


def points(p) -> np.ndarray:
    return np.asarray(p, float).reshape(-1, 3) @ AXES.T * WU_TO_BLOCKS


def unpoints(p) -> np.ndarray:
    """The way back from :func:`points`."""
    return np.asarray(p, float).reshape(-1, 3) @ AXES / WU_TO_BLOCKS


def vectors(v) -> np.ndarray:
    return np.asarray(v, float).reshape(-1, 3) @ AXES.T


def quat_matrix(q) -> np.ndarray:
    """Rotation matrix of a kit quaternion (i, j, k, w): node axes to parent axes."""
    x, y, z, w = (float(c) for c in q)
    n = (x * x + y * y + z * z + w * w) ** 0.5 or 1.0
    x, y, z, w = x / n, y / n, z / n, w / n
    return np.array([
        [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
        [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
        [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)]])


def bind_pose(nodes) -> list[tuple[np.ndarray, np.ndarray]]:
    """(rotation, translation) of every render-model node in Halo model space."""
    out: list[tuple[np.ndarray, np.ndarray]] = []
    for node in nodes:
        r, t = quat_matrix(node["default rotation"]), np.array(node["default translation"], float)
        parent = node["parent node"]
        if parent >= 0:
            pr, pt = out[parent]
            r, t = pr @ r, pr @ t + pt
        out.append((r, t))
    return out


def stored_inverse(node) -> tuple[np.ndarray, np.ndarray]:
    """The engine's own inverse bind transform (rotation, translation) for one node.

    The 14 floats after the bind pose are scale, forward, left, up, position, distance; the kit's
    field names are listed in a different order than the data, so they are read by position.
    """
    first = node.definition.by_name["inverse forward"].offset
    f = np.frombuffer(node.tag.data, "<f4", 14, node.raw + first).astype(float)
    return np.stack([f[1:4], f[4:7], f[7:10]], axis=1) * f[0], f[10:13]
