"""What grows and lies about in a level by the thousands: grass, ferns, vines, stones.

``maps/<name>.green``::

    "HGR2" u32 header length, header (json), vertices, indices, both as ``packed.py`` has it

A vertex: position 3 x i32, texture place f16x2, light f16x3 and how far the wind moves it f16, from there to
where it is rooted f16x3 and nothing. Halo lights one plant all over with what falls on the ground beneath it; only what
its files call shaded is darker on the far side.
"""
from __future__ import annotations

import json
import struct

import numpy as np

from converter.h3ek import models, packed, space
from converter.h3ek.tagfile import TagFile

VERTEX = np.dtype([("position", "<f4", 3), ("uv", "<f2", 2), ("light", "<f2", 4), ("root", "<f2", 4)])
#: What is drawn together is no bigger than this many blocks.
PIECE = 16
#: So far, in blocks, something may be moved to lie on the blocks that stand for the ground it lay on.
DROP = 1.4
#: The kinds of the files that move in the wind, that are darker on one side, and that take only the sun.
WINDY, SHADED = (0, 4), 5
#: How much of the brightest light a surface facing it gives back, as ``halo_model.fsh`` has it.
BRIGHT = 0.281


def lights(terms: np.ndarray, normal: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """What falls on surfaces facing ``normal``, and which way the brightest light is, as ``halo_probe.glsl`` works it out."""
    every, red, green, blue = terms[:, 0:3], terms[:, 4:7], terms[:, 8:11], terms[:, 12:15]
    bright = np.maximum(terms[:, [3, 7, 11]], 0)
    way = red * 0.212656 + green * 0.715158 + blue * 0.0721856
    size = np.linalg.norm(way, axis=1, keepdims=True)
    way = np.where(size > 1e-5, way / np.maximum(size, 1e-9), [[0.0, 1.0, 0.0]])
    rest = every - 0.2820948 * bright
    lean = np.stack([((c - 0.4886025 * way * bright[:, i:i + 1]) * normal).sum(1) for i, c in enumerate((red, green, blue))], 1)
    around = np.maximum((0.886227 * rest + 1.023328 * lean) / np.pi, 0)
    return around + bright * BRIGHT * np.maximum((way * normal).sum(1, keepdims=True), 0), way


def _meshes(kit, root) -> list[tuple[np.ndarray, np.ndarray, np.ndarray]]:
    """Positions, texture places and triangles of each of a set's plants, in the order its kinds count them."""
    model = TagFile(kit.read(f"tags/{root['render model'].path}.render_model")).root
    geometry = model["render geometry"]
    row, temporary = geometry["meshes"][0], geometry["per mesh temporary"][0]
    runs = {"rigid node index": 0, "index buffer type": row.get("index buffer type", 5),
            "parts": [{"index start": s["index start"], "index count": s["index count"], "render method index": i, "part type": 0}
                      for i, s in enumerate(row["subparts"])]}
    vertices, indices, parts = models.mesh(temporary, runs, b"", 1, models._bounds(geometry))
    names = [p["name"] for p in model["instance placements"]]
    by = {names[p["material"]] if p["material"] < len(names) else "": p for p in parts}
    out = []
    for wanted in root["render model instance names"]:
        p = by.get(wanted["name"])
        if p is None:
            out.append(None)
            continue
        used, back = np.unique(indices[p["start"]:p["start"] + p["count"]].astype(np.int64), return_inverse=True)
        out.append((vertices["position"][used].astype(float), vertices["uv"][used].astype(float), back.reshape(-1)))
    return out


def _dropped(build, at: np.ndarray, out: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """Moved along ``out`` onto the face of the nearest block, and whether there is one."""
    steps = np.arange(-DROP, DROP + 0.01, 0.0625)
    line = at[:, None] + out[:, None] * steps[None, :, None]
    full = build.fills(line.reshape(-1, 3)).reshape(len(at), -1)
    edge = full[:, :-1] & ~full[:, 1:]
    middle = (steps[:-1] + steps[1:]) / 2
    far = np.where(edge, np.abs(middle), 9)
    best = far.argmin(1)
    found = far[np.arange(len(at)), best] < 9
    low, high = steps[best], steps[best + 1]
    for _ in range(4):
        half = (low + high) / 2
        inside = build.fills(at + out * half[:, None])
        low, high = np.where(inside, half, low), np.where(inside, high, half)
    return np.where(found[:, None], at + out * ((low + high) / 2)[:, None], at), found


def _wind(kit, level: str) -> list[float]:
    """Which way the wind of a level blows, in blocks a second, and how large its gusts are."""
    folder, _, name = level.rpartition("/")
    path = f"tags/{folder}/wind_{name}.wind"
    root = TagFile(kit.read(path if path in kit.entries else "tags/globals/default_wind.wind")).root

    def middle(field: str) -> float:
        low, high = struct.unpack_from("<2f", bytes(root[field]["Mapping"]["data"]), 4)
        return (low + high) / 2

    way = np.radians(middle("direction"))
    blows = space.vectors([np.cos(way), np.sin(way), 0])[0]
    return [round(float(v), 4) for v in (blows[0], blows[2], middle("speed") * space.WU_TO_BLOCKS, max(root["gust size"], 10.0) * space.WU_TO_BLOCKS)]


class Sown:
    """All that grows in a level, before it is known what it stands on."""

    def __init__(self, kit, level: str, scenario) -> None:
        self.wind = _wind(kit, level)
        self.sets = []
        for one in (o for group in scenario["decorators"] for o in group["sets"]):
            rows = one["placements"]
            if not one["decorator set"] or not len(rows):
                continue
            root = TagFile(kit.read(f"tags/{one['decorator set'].path}.decorator_set")).root
            out = space.vectors([p["original normal"] for p in rows])
            self.sets.append((root, _meshes(kit, root), space.points([p["position"] for p in rows]), {
                "out": out / np.maximum(np.linalg.norm(out, axis=1, keepdims=True), 1e-9),
                "turn": np.array([space.AXES @ space.quat_matrix(p["rotation"]) @ space.AXES.T for p in rows]),
                "size": np.array([p["scale"] for p in rows], float),
                "tint": np.array([list(p["tint color"])[:3] for p in rows], float),
                "moves": np.array([(p["motion scale"] & 255) / 256 for p in rows]) * space.WU_TO_BLOCKS,
                "kind": np.array([p["type index"] for p in rows])}))


def write(sown: Sown, build, pages: np.ndarray, core=None) -> tuple[bytes, set[str]]:
    """
    The file, and the pictures it takes.

    :param core: for a part of a level: only what stands in this box, its low and its high corner, on what ``build`` has there
    """
    pictures: set[str] = set()
    sets, heaps = [], []
    lit = build.lit(pages)
    for root, meshes, places, rest in sown.sets:
        kinds = [k["mesh"] for k in root["decorator types"]]
        at = places + build.shift
        near = ((at > (build.low if core is None else core[0])) & (at < (build.high if core is None else core[1]))).all(1)
        if core is not None:
            at, rest = at[near], {k: v[near] for k, v in rest.items()}
            if not len(at):
                continue
            near = lit(at + rest["out"] * 0.05, rest["out"])[1]
            if not near.any():
                continue
        out, turn, size, tint, moves, kind = (rest[k] for k in ("out", "turn", "size", "tint", "moves", "kind"))
        # On blocks what stands on the ground stands on their tops, however the ground leaned.
        lies = np.where(np.abs(out[:, 1:2]) > 0.6, np.sign(out) * [[0, 1, 0]], out)
        place, _ = _dropped(build, at, lies)
        light, way = lights(lit(at + out * 0.05, out)[0], out)
        light = light * tint
        shader = root.get("render shader", 0)
        dark, bright = (root.get(k) or 0.0 for k in ("shaded dark", "shaded bright"))
        shaded = shader == SHADED and dark + bright > 0
        number = len(sets)
        path = root["texture"].path
        pictures.add(path)
        sets.append({"tex": path, "start": round(root["start fade"] * space.WU_TO_BLOCKS, 2), "end": round(root["end fade"] * space.WU_TO_BLOCKS, 2)})
        for k in np.unique(kind[near]):
            mesh = meshes[kinds[k]] if 0 <= k < len(kinds) and 0 <= kinds[k] < len(meshes) else None
            if mesh is None:
                continue
            shape, uv, run = mesh
            who = np.nonzero(near & (kind == k))[0]
            turned = np.einsum("nij,vj->nvi", turn[who], shape) * size[who, None, None]
            made = np.zeros((len(who), len(shape)), VERTEX)
            spot = place[who, None] + turned
            made["position"], made["uv"] = spot, uv[None]
            glow = np.repeat(light[who, None], len(shape), 1)
            if shaded:
                lean = (turned * way[who, None]).sum(2) / np.maximum(np.linalg.norm(turned, axis=2), 1e-6)
                glow = glow * (np.clip(lean, 0, 1) * bright + dark)[..., None]
            made["light"][..., :3] = glow
            if shader in WINDY:
                made["light"][..., 3] = moves[who, None] * np.clip(shape[None, :, 1] / space.WU_TO_BLOCKS, 0, 1)
            made["root"][..., :3] = (place - lies * 0.06)[who, None] - spot
            heaps.append((number, made, run))
    # Whatever has one picture and lies together goes together.
    vertices, indices, parts, v0, i0 = [], [], [], 0, 0
    for number in range(len(sets)):
        some = [h for h in heaps if h[0] == number]
        cells: dict[tuple, list] = {}
        for _, made, run in some:
            cell = np.floor((made["position"][:, 0] + made["root"][:, 0, :3]) / PIECE).astype(int)
            for c in np.unique(cell, axis=0):
                cells.setdefault(tuple(c.tolist()), []).append((made[(cell == c).all(1)], run))
        for c in sorted(cells):
            start, low, high = i0, np.full(3, 1e9), np.full(3, -1e9)
            for made, run in cells[c]:
                flat = made.reshape(-1)
                first = np.arange(len(made))[:, None] * made.shape[1] + v0
                index = (first + run[None]).reshape(-1)
                vertices.append(flat)
                indices.append(index.astype("<u4"))
                low, high = np.minimum(low, flat["position"].min(0)), np.maximum(high, flat["position"].max(0))
                v0 += len(flat)
                i0 += len(index)
            parts.append({"set": number, "start": start, "count": i0 - start, "box": [round(float(x), 2) for x in (*low, *high)]})
    header = {"wind": sown.wind, "sets": sets, "parts": parts, "vertices": v0, "indices": i0}
    text = json.dumps(header, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    body = packed.rows(packed.steps(np.concatenate(vertices), position=packed.PLACE)) + packed.corners(np.concatenate(indices)) if vertices else packed.NOTHING * 2
    return b"HGR2" + struct.pack("<I", len(text)) + text + body, pictures
