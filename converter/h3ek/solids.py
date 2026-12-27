"""What shots can hit: every face of a kit collision model, on its bone, in the game's axes and blocks.

One ``solids/<kit path>.json`` per collision model::

    {"materials": ["head", "shield", ...],
     "parts": [{"region": "body", "permutation": "standard", "bone": "head",
                "points": [x, y, z, ...], "faces": [[material, corner, corner, ...], ...]}]}

Corners run counter-clockwise seen from outside.
"""
from __future__ import annotations

from typing import Any

import numpy as np

from converter.h3ek import space
from converter.h3ek.tagfile import Struct


def _corners(bsp: Struct, first: int, surface: int) -> list[int]:
    """Walks the ring of edges around a face."""
    # The kit reads these numbers with a sign; large levels have more edges than that leaves room for.
    edges, out, first = bsp["edges"], [], first & 0xFFFF
    at = first
    for _ in range(256):
        edge = edges[at]
        left = edge["left surface"] & 0xFFFF == surface
        out.append((edge["start vertex"] if left else edge["end vertex"]) & 0xFFFF)
        at = (edge["forward edge"] if left else edge["reverse edge"]) & 0xFFFF
        if at == first:
            return out
    raise ValueError(f"face {surface} never closes")


def _side(points: np.ndarray, corners: list[int], bsp: Struct, index: int) -> list[int]:
    """The corners in the order that makes them face the way the kit's plane does."""
    p = points[corners]
    normal = np.zeros(3)
    for i in range(len(p)):
        normal += np.cross(p[i], p[(i + 1) % len(p)])
    if index < 0:  # the top bit says the plane is used from behind
        plane = -np.array(bsp["planes"][index & 0x7FFF]["plane"][:3])
    else:
        plane = np.array(bsp["planes"][index]["plane"][:3])
    return corners if normal @ plane >= 0 else corners[::-1]


def convert(root: Struct) -> dict[str, Any]:
    parts = []
    for region in root["regions"]:
        for permutation in region["permutations"]:
            for held in permutation["bsps"]:
                bsp = held["bsp"]
                points = np.array([v["point"][:3] for v in bsp["vertices"]], dtype=float).reshape(-1, 3)
                faces = []
                for i, face in enumerate(bsp["surfaces"]):
                    if face["first edge"] < 0:
                        continue
                    corners = _side(points, _corners(bsp, face["first edge"], i), bsp, face["plane"])
                    faces.append([face["material"], *corners])
                if faces:
                    parts.append({"region": region["name"], "permutation": permutation["name"],
                                  "bone": root["nodes"][held["node index"]]["name"],
                                  "points": np.round(space.points(points), 4).ravel().tolist(), "faces": faces})
    return {"materials": [m["name"] for m in root["materials"]], "parts": parts}
