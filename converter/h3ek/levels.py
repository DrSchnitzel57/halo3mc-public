"""The ground and walls of a level as one model of the game's own (``models.py``), and what stands about in it.

A level's shell comes in clusters, already where they belong, and as rocks, panels and railings set down many
times over. Here every one of them is put in its place and sorted by material into a few large meshes, for a
scene that is looked at rather than walked through.
"""
from __future__ import annotations

import json
import math
import struct

import numpy as np

from converter.h3ek import models, space
from converter.h3ek.tagfile import TagFile

FULL = 60000


def turn(yaw: float, pitch: float, roll: float) -> np.ndarray:
    """Halo's angles as a matrix whose columns are where forward, left and up point."""
    cy, sy, cp, sp, cr, sr = math.cos(yaw), math.sin(yaw), math.cos(pitch), math.sin(pitch), math.cos(roll), math.sin(roll)
    return np.array([[cy, -sy, 0], [sy, cy, 0], [0, 0, 1]]) @ np.array([[cp, 0, -sp], [0, 1, 0], [sp, 0, cp]]) \
        @ np.array([[1, 0, 0], [0, cr, -sr], [0, sr, cr]])


def quaternion(m: np.ndarray) -> list[float]:
    """A turn as x, y, z, w in the game's axes."""
    w = math.sqrt(max(0.0, 1.0 + m[0, 0] + m[1, 1] + m[2, 2])) / 2
    x = math.sqrt(max(0.0, 1.0 + m[0, 0] - m[1, 1] - m[2, 2])) / 2
    y = math.sqrt(max(0.0, 1.0 - m[0, 0] + m[1, 1] - m[2, 2])) / 2
    z = math.sqrt(max(0.0, 1.0 - m[0, 0] - m[1, 1] + m[2, 2])) / 2
    x, y, z = math.copysign(x, m[2, 1] - m[1, 2]), math.copysign(y, m[0, 2] - m[2, 0]), math.copysign(z, m[1, 0] - m[0, 1])
    return models._quaternion((x, y, z, w))


def _boxes(geometry) -> list:
    """Every mesh of a level has a box of its own to be unpacked from."""
    out = []
    for info in geometry["compression info"]:
        out.append(models._bounds({"compression info": [info]}))
    return out


class Shell:
    """A level's geometry as it is stored."""

    def __init__(self, tag: bytes):
        self.root = TagFile(tag).root
        self.geometry = self.root["render geometry"]
        self.boxes = _boxes(self.geometry)
        self.known: dict[tuple[int, int], tuple] = {}
        self.definitions = self._definitions()

    def _definitions(self):
        for raw in self.root["resource interface"]["raw_resources"]:
            return raw["raw_items"]["instanced geometries definitions"]
        return []

    def mesh(self, index: int, box: int = -1):
        """Vertices (not yet placed), triangles and parts; None when there is nothing to it."""
        key = (index, box)
        if key not in self.known:
            temporary = self.geometry["per mesh temporary"][index]
            if index < 0 or not len(temporary["raw vertices"]):
                self.known[key] = None
            else:
                prt = self.geometry["per_mesh_prt_data"]
                light = bytes(prt[index]["mesh pca data"]) if index < len(prt) else b""
                area = self.boxes[box] if 0 <= box < len(self.boxes) else (np.zeros(3), np.ones(3), np.zeros(2), np.ones(2))
                self.known[key] = models.mesh(temporary, self.geometry["meshes"][index], light, 1, area)
        return self.known[key]

    def pieces(self):
        """(mesh, box, matrix, place) of everything in it; the first is the level's own ground."""
        for cluster in self.root["clusters"]:
            yield cluster["mesh index"], -1, None, None
        for one in self.root["instanced geometry instances"]:
            number = one["instance definition"]
            if not 0 <= number < len(self.definitions):
                continue
            what = self.definitions[number]
            matrix = np.stack([np.array(one["forward"]), np.array(one["left"]), np.array(one["up"])], 1) * one["scale"]
            yield what["mesh index"], what["compression index"], matrix, np.array(one["position"])


def _placed(vertices: np.ndarray, matrix, place) -> np.ndarray:
    if matrix is None:
        return vertices
    # The same move in the game's axes, which are Halo's turned about and scaled.
    basis = space.vectors(np.eye(3)).T
    m = basis @ matrix @ np.linalg.inv(basis)
    out = vertices.copy()
    out["position"] = vertices["position"] @ m.T + space.points(place)[0]
    straight = np.linalg.inv(m).T
    for field, by in (("normal", straight), ("tangent", m)):
        v = vertices[field][:, :3].astype(float) @ by.T
        v /= np.maximum(np.linalg.norm(v, axis=1, keepdims=True), 1e-9)
        out[field][:, :3] = np.rint(v * 32767).astype("<i2")
    way = vertices["light"][:, :3].astype(float)
    size = np.linalg.norm(way, axis=1, keepdims=True)
    way = way @ straight.T
    way *= size / np.maximum(np.linalg.norm(way, axis=1, keepdims=True), 1e-9)
    out["light"][:, :3] = np.rint(np.clip(way, -127, 127)).astype("i1")
    return out


def convert(tag: bytes, materials, name: str) -> bytes:
    """The ``HKM1`` bytes of a ``.scenario_structure_bsp``."""
    shell = Shell(tag)
    heaps: dict[tuple[int, int], list] = {}
    for index, box, matrix, place in shell.pieces():
        found = shell.mesh(index, box) if index >= 0 else None
        if found is None:
            continue
        vertices, indices, parts = found
        vertices = _placed(vertices, matrix, place)
        for part in parts:
            run = indices[part["start"]:part["start"] + part["count"]].astype(np.int64)
            used, back = np.unique(run, return_inverse=True)
            heaps.setdefault((part["material"], part.get("clear", 0)), []).append((vertices[used], back))
    meshes, all_v, all_i, v0, i0 = [], [], [], 0, 0

    def close(material: int, clear: int, vs: list, ts: list) -> None:
        nonlocal v0, i0
        if not vs:
            return
        v, t = np.concatenate(vs), np.concatenate(ts)
        low, high = v["position"].min(0), v["position"].max(0)
        meshes.append({"vertex": v0, "vertices": len(v), "parts": [{"material": material, "start": i0, "count": len(t), **({"clear": 1} if clear else {})}],
                       "box": [round(float(x), 4) for x in (*low, *high)]})
        all_v.append(v)
        all_i.append(t.astype("<u2"))
        v0 += len(v)
        i0 += len(t)

    for (material, clear), pieces in sorted(heaps.items()):
        vs, ts, n = [], [], 0
        for v, t in pieces:
            if n + len(v) > FULL:
                close(material, clear, vs, ts)
                vs, ts, n = [], [], 0
            vs.append(v)
            ts.append(t + n)
            n += len(v)
        close(material, clear, vs, ts)
    worn = {p["material"] for m in meshes for p in m["parts"]}
    header = {
        "name": name, "nodes": [{"name": "level", "parent": -1, "t": [0.0, 0.0, 0.0], "r": [0.0, 0.0, 0.0, 1.0]}],
        "markers": [], "meshes": meshes, "regions": [{"name": f"piece{i}", "perms": [{"name": "default", "mesh": i}]} for i in range(len(meshes))],
        "materials": [materials(m["render method"].group, m["render method"].path) if m["render method"] and i in worn else None
                      for i, m in enumerate(shell.root["materials"])],
    }
    text = json.dumps(header, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    return models.MAGIC + struct.pack("<3I", len(text), v0, i0) + text + b"".join(v.tobytes() for v in all_v) + b"".join(t.tobytes() for t in all_i)
