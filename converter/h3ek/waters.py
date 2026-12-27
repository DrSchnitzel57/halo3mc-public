"""The rivers and seas of Halo's levels: their surfaces with how deep it is under each corner, and the pictures of their waves.

Water goes at the end of a map's ``.look`` file (``maps.py``), its corners as ``VERTEX`` says. Waves are sixteen pictures
that follow each other in time; ``sheet`` lays them out on one, four by four, each with a rim of its other side.
"""
from __future__ import annotations

import struct
from typing import Any

import numpy as np

from converter.h3ek import bitmaps, packed, space

#: Place, where on the waves and on the whole of the water, how big its waves are and how deep it is (blocks), light map.
VERTEX = np.dtype([("position", "<f4", 3), ("uv", "<f4", 2), ("whole", "<f4", 2), ("local", "<f4", 2), ("normal", "<i2", 4), ("tangent", "<i2", 4),
                   ("map", "<u2", 2)])
WAVES = ("wave_displacement_array", "wave_slope_array")
TILE, RIM = 128, 8


def surface(level, shift, names) -> tuple[dict[str, Any], bytes]:
    """The level's water: what the header says of it, and its corners and triangles."""
    cooked = level.light["imported geometry"]
    warm = level.warm()
    soups: dict[int, list[np.ndarray]] = {}
    for cluster in level.root["clusters"]:
        index = cluster["mesh index"]
        if index < 0:
            continue
        raw = cooked["per mesh temporary"][index]
        found = warm.mesh(index, -1)
        if found is None or not len(raw["raw water data"]):
            continue
        water = raw["raw water data"][0]
        vertices, indices, parts = found
        wet = [p for p in parts if names[p["material"]] and names[p["material"]].group == "rmw "]
        flat = np.concatenate([indices[p["start"]:p["start"] + p["count"]] for p in wet]).astype(np.int64) if wet else np.zeros(0, np.int64)
        told = np.array([w["word"] for w in water["raw water indices"]], np.int64) & 0xFFFF
        if not len(flat) or len(told) != len(flat):
            continue
        local = np.array([v["local info"][:2] for v in water["raw water vertices"]], float)
        whole = np.array([v["base texcoord"][:2] for v in water["raw water vertices"]], float)
        lit = np.asarray(raw["raw vertices"].array()["lightmap texcoord"], float)
        row = np.concatenate([vertices["position"][flat] + shift, vertices["uv"][flat], whole[told], local[told] * space.WU_TO_BLOCKS,
                              vertices["normal"][flat][:, :3] / 32767.0, vertices["tangent"][flat][:, :3] / 32767.0, lit[flat]], 1).reshape(-1, 3, 17)
        at = 0
        for p in wet:
            soups.setdefault(p["material"], []).append(row[at:at + p["count"] // 3])
            at += p["count"] // 3
    corners, triangles, rows, v0, i0 = [], [], [], 0, 0
    for material, some in sorted(soups.items()):
        soup = np.concatenate(some)
        middle = soup[:, :, :3].mean(1)
        cell = np.floor(middle / 48).astype(int)
        cell[np.abs(cell).max(1) > 12] = 99
        for c in np.unique(cell, axis=0):
            here = soup[(cell == c).all(1)].reshape(-1, 17)
            each, back = np.unique(np.round(here, 5), axis=0, return_inverse=True)
            made = np.zeros(len(each), VERTEX)
            made["position"], made["uv"], made["whole"], made["local"] = each[:, :3], each[:, 3:5], each[:, 5:7], each[:, 7:9]
            made["normal"][:, :3] = np.rint(_unit(each[:, 9:12]) * 32767)
            made["tangent"][:, :3] = np.rint(_unit(each[:, 12:15]) * 32767)
            made["map"] = np.rint(np.clip(each[:, 15:17], 0, 1) * 65535)
            corners.append(made)
            triangles.append((back.reshape(-1) + v0).astype("<u4"))
            low, high = each[:, :3].min(0) - (1, 1.5, 1), each[:, :3].max(0) + (1, 1.5, 1)
            rows.append({"material": int(material), "start": i0, "count": len(back.reshape(-1)), "box": [round(float(x), 2) for x in (*low, *high)]})
            v0 += len(each)
            i0 += rows[-1]["count"]
    return {"vertices": v0, "indices": i0, "parts": rows}, packed.rows(np.concatenate(corners)) + packed.corners(np.concatenate(triangles)) if rows else b""


def _unit(v: np.ndarray) -> np.ndarray:
    return v / np.maximum(np.linalg.norm(v, axis=1, keepdims=True), 1e-9)


def sheet(tag: bytes) -> bytes:
    """Sixteen waves on one picture, as an ``H3TX`` file: signed numbers moved to where a half is nothing."""
    image = bitmaps.images(bitmaps.convert(tag))[0]
    size = TILE + 2 * RIM
    levels = []
    for mip in range(4):
        edge, rim, tile = size >> mip, RIM >> mip, TILE >> mip
        page = np.zeros((edge * 4, edge * 4, 4), np.uint8)
        for layer in range(16):
            one = bitmaps.decode(image, min(layer, image["layers"] - 1), mip)
            one = one[:tile, :tile].astype(int)
            if image["format"] == 22:
                one = np.clip((one - 128) * 2, 0, 255)  # signed, but only the upper half is used
            one = one.astype(np.uint8)
            y, x = layer // 4 * edge, layer % 4 * edge
            page[y:y + edge, x:x + edge] = np.pad(one, ((rim, rim), (rim, rim), (0, 0)), "wrap")
        levels.append(page[..., [2, 1, 0, 3]].tobytes())
    data = b"".join(levels)
    return bitmaps.MAGIC + struct.pack("<4BI", bitmaps.VERSION, bitmaps.FLAT, 3, 0, 1) \
        + struct.pack("<3H2B2I", size * 4, size * 4, 1, 4, 11, 0, len(data)) + data
