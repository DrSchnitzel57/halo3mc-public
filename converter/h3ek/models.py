"""Kit render models to the game's model file: Bungie's own vertices, tangents and ambient light.

One file holds everything a kit ``.render_model`` holds: every region and permutation (ranks, armour
pieces, damage states), all bones and markers, and the finished material list. Vertices are written
exactly as the graphics card reads them, so loading a model is one copy.

``HKM1``, little endian::

    char[4] magic   u32 json bytes   u32 vertices   u32 indices
    json (padded to 4 bytes)
    vertex[vertices]   48 bytes each
    u16[indices]       triangle lists; relative to the owning mesh's first vertex

vertex: f32 position[3], uv[2]; s16 normal[4], tangent[4] (w: binormal side); u8 bones[4],
weights[4]; s8 light[4]. ``light`` is Bungie's baked self-shadowing: xyz is the direction the open
sky is seen from (as long as the bone-space normal when nothing is in the way), w is how open it is.

Positions, bones and markers are in Minecraft model space (see ``space``).
"""
from __future__ import annotations

import json
import struct
from typing import Any

import numpy as np

from converter.h3ek import space
from converter.h3ek.tagfile import TagFile

MAGIC = b"HKM1"
VERTEX = np.dtype([("position", "<f4", 3), ("uv", "<f4", 2), ("normal", "<i2", 4), ("tangent", "<i2", 4),
                   ("bones", "u1", 4), ("weights", "u1", 4), ("light", "i1", 4)])
#: Unoccluded transfer of a clear sky: constant and linear terms of a clamped cosine.
OPEN_CONSTANT, OPEN_LINEAR = 0.28209479, 0.32573500
TRANSPARENT_PART = 4


def _quaternion(q) -> list[float]:
    x, y, z, w = (float(c) for c in q)
    n = (x * x + y * y + z * z + w * w) ** 0.5 or 1.0
    return [round(v / n, 7) for v in (-y, z, -x, w)]


def _point(p) -> list[float]:
    return [round(float(v), 6) for v in space.points(p)[0]]


def triangles(strip: np.ndarray) -> np.ndarray:
    """A triangle strip as a list, winding kept and collapsed triangles dropped."""
    s = strip.astype(np.int64)
    if len(s) < 3:
        return np.empty((0, 3), np.int64)
    t = np.stack([s[:-2], s[1:-1], s[2:]], 1)
    odd = np.arange(len(t)) % 2 == 1
    t[odd] = t[odd][:, [1, 0, 2]]
    keep = (t[:, 0] != t[:, 1]) & (t[:, 1] != t[:, 2]) & (t[:, 0] != t[:, 2]) & (t.max(1) < 0xFFFF)
    return t[keep]


def _light(raw: bytes, count: int, normals: np.ndarray) -> np.ndarray:
    """Baked transfer per vertex as (open direction, openness), both 1 for an open surface."""
    out = np.concatenate([normals, np.ones((count, 1))], 1)
    values = np.frombuffer(raw, "<f4")
    if not count or not len(values) or len(values) % count:
        return out
    terms = len(values) // count // 3
    grey = values.reshape(count, 3, terms).mean(1) if terms in (1, 4, 9) else None
    if grey is None or not np.isfinite(grey).all():
        return out
    out[:, 3] = grey[:, 0] / OPEN_CONSTANT
    if terms == 1:
        out[:, :3] = normals * out[:, 3:4]
    else:
        # The baker's axes: y, z, x with y and x mirrored.
        out[:, :3] = space.vectors(np.stack([-grey[:, 3], -grey[:, 1], grey[:, 2]], 1)) / OPEN_LINEAR
    return out


def _snorm(values: np.ndarray, top: int, kind: str) -> np.ndarray:
    return np.rint(np.clip(values, -1, 1) * top).astype(kind)


def _bounds(geometry) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    """Low corner and size of the boxes positions and texture coordinates are stored inside of."""
    low, size, uv_low, uv_size = np.zeros(3), np.ones(3), np.zeros(2), np.ones(2)
    for info in geometry["compression info"]:
        a, b = info["position bounds 0"], info["position bounds 1"]
        u, v = info["texcoord bounds 0"], info["texcoord bounds 1"]
        if info["compression flags"] & 1:  # x low, x high, y low; y high, z low, z high
            low, size = np.array([a[0], a[2], b[1]]), np.array([a[1] - a[0], b[0] - a[2], b[2] - b[1]])
        if info["compression flags"] & 2:
            uv_low, uv_size = np.array([u[0], v[0]]), np.array([u[1] - u[0], v[1] - v[0]])
        break
    return low, size, uv_low, uv_size


def mesh(temporary, mesh_row, prt: bytes, bones: int, box, own=()) -> tuple[np.ndarray, np.ndarray, list[dict[str, Any]]]:
    """Vertices, indices and parts of one kit mesh.

    :param own: the bones a mesh counts as its own 0, 1, 2, for models with more of them than one mesh could name
    """
    raw = temporary["raw vertices"].array()
    count = len(raw)
    out = np.zeros(count, VERTEX)
    normals = space.vectors(raw["normal"])
    normals /= np.maximum(np.linalg.norm(normals, axis=1, keepdims=True), 1e-9)
    tangents = space.vectors(raw["tangent"])
    tangents -= normals * (tangents * normals).sum(1, keepdims=True)
    length = np.linalg.norm(tangents, axis=1, keepdims=True)
    tangents = np.where(length > 1e-6, tangents / np.maximum(length, 1e-9), [[1.0, 0.0, 0.0]])
    side = (np.cross(normals, tangents) * space.vectors(raw["binormal"])).sum(1)
    low, size, uv_low, uv_size = box
    out["position"] = space.points(np.asarray(raw["position"], float) * size + low)
    out["uv"] = np.asarray(raw["texcoord"], float) * uv_size + uv_low
    out["normal"][:, :3] = _snorm(normals, 32767, "<i2")
    out["tangent"][:, :3] = _snorm(tangents, 32767, "<i2")
    out["tangent"][:, 3] = np.where(side < 0, -32767, 32767)

    index = np.array(raw["node indices"], np.int64)
    weight = np.array(raw["node weights"], float)
    rigid = mesh_row["rigid node index"]
    if rigid >= 0:
        index[:], weight[:] = [rigid, 0, 0, 0], [1.0, 0, 0, 0]
    weight[index < 0] = 0.0
    index[index < 0] = 0
    if len(own):
        index = np.asarray(own, np.int64)[index]
    if index.size and index.max() >= bones:
        raise ValueError(f"vertex uses bone {index.max()} of {bones}")
    total = weight.sum(1, keepdims=True)
    weight = np.where(total > 1e-6, weight / np.maximum(total, 1e-9), [[1.0, 0, 0, 0]])
    whole = np.floor(weight * 255).astype(np.int64)
    whole[np.arange(count), weight.argmax(1)] += 255 - whole.sum(1)
    out["bones"], out["weights"] = index, whole
    light = _light(prt, count, normals)
    out["light"] = _snorm(light, 127, "i1")

    words = np.asarray(temporary["raw indices"].array()["word"], np.int64) & 0xFFFF
    strips = mesh_row.get("index buffer type", 5) == 5  # older tags hold strips and do not say so
    lists, parts, at = [], [], 0
    for part in mesh_row["parts"]:
        start, length = part["index start"], part["index count"]
        run = words[start:start + length]
        tri = triangles(run) if strips else run[:len(run) // 3 * 3].reshape(-1, 3)
        if not len(tri):
            continue
        parts.append({"material": part["render method index"], "start": at, "count": int(tri.size),
                      **({"clear": 1} if part["part type"] == TRANSPARENT_PART else {})})
        lists.append(tri.reshape(-1))
        at += int(tri.size)
    indices = np.concatenate(lists) if lists else np.empty(0, np.int64)
    if len(indices):
        a, b, c = (out["position"][indices[i::3]].astype(float) for i in range(3))
        facing = (np.cross(b - a, c - a) * normals[indices[::3]]).sum(1)
        if (facing < 0).sum() > (facing > 0).sum():  # keep every model counter-clockwise from outside
            indices = indices.reshape(-1, 3)[:, ::-1].reshape(-1)
    return out, indices.astype("<u2"), parts


def convert(tag: bytes, materials, keep=None) -> bytes:
    """The ``HKM1`` bytes of a ``.render_model``. ``materials(group, path)`` gives a material;
    ``keep(permutation)`` may leave out pieces the game never shows."""
    root = TagFile(tag).root
    geometry = root["render geometry"]
    regions = [{"name": r["name"], "perms": [{"name": p["name"], "mesh": p["mesh index"]}
                                             for p in r["permutations"] if keep is None or keep(p["name"])]}
               for r in root["regions"]]
    if any(m["mesh flags"] & 2 for m in geometry["meshes"]):  # see-through layers, the nearest region first
        regions.reverse()
    shown = {p["mesh"] for r in regions for p in r["perms"]} if keep else None
    nodes = [{"name": n["name"], "parent": n["parent node"], "t": _point(n["default translation"]),
              "r": _quaternion(n["default rotation"])} for n in root["nodes"]]
    prt = geometry["per_mesh_prt_data"]
    named = geometry["per mesh node map"] if "per mesh node map" in geometry else ()
    box = _bounds(geometry)
    vertices, indices, meshes, v0, i0 = [], [], [], 0, 0
    for i, row in enumerate(geometry["meshes"]):
        temporary = geometry["per mesh temporary"][i]
        if not len(temporary["raw vertices"]) or (shown is not None and i not in shown):
            meshes.append({"vertex": v0, "vertices": 0, "parts": []})
            continue
        light = bytes(prt[i]["mesh pca data"]) if i < len(prt) else b""
        own = [n["node index"] & 0xFF for n in named[i]["node map"]] if i < len(named) else ()
        v, t, parts = mesh(temporary, row, light, max(1, len(nodes)), box, own)
        for p in parts:
            p["start"] += i0
        low, high = v["position"].min(0), v["position"].max(0)
        meshes.append({"vertex": v0, "vertices": len(v), "parts": parts,
                       "box": [round(float(x), 4) for x in (*low, *high)]})
        vertices.append(v)
        indices.append(t)
        v0 += len(v)
        i0 += len(t)
    markers = []
    for group in root["marker groups"]:
        for m in group["markers"]:
            markers.append({"name": group["name"], "node": max(0, m["node index"]),
                            "t": _point(m["translation"]), "r": _quaternion(m["rotation"]),
                            **({"region": m["region index"], "perm": m["permutation index"]}
                               if m["region index"] >= 0 else {})})
    worn = {p["material"] for m in meshes for p in m["parts"]}
    header = {
        "name": root["name"], "nodes": nodes, "markers": markers, "meshes": meshes, "regions": regions,
        "materials": [materials(m["render method"].group, m["render method"].path)
                      if m["render method"] and i in worn else None for i, m in enumerate(root["materials"])],
    }
    text = json.dumps(header, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    body = b"".join(v.tobytes() for v in vertices) + b"".join(t.tobytes() for t in indices)
    return MAGIC + struct.pack("<3I", len(text), v0, i0) + text + body


def read(data: bytes) -> tuple[dict[str, Any], np.ndarray, np.ndarray]:
    """Header, vertices and indices of an ``HKM1`` file."""
    if data[:4] != MAGIC:
        raise ValueError("not an HKM1 file")
    text, vertices, indices = struct.unpack_from("<3I", data, 4)
    at = 16 + text
    v = np.frombuffer(data, VERTEX, vertices, at)
    return json.loads(data[16:at]), v, np.frombuffer(data, "<u2", indices, at + v.nbytes)
