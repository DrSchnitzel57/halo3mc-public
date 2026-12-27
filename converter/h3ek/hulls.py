"""Collision hulls: Halo's own physics shapes, placed where they sit on the model.

Output (one JSON per object) is what every collider in the mod uses: vehicles against terrain,
players and mobs against vehicles, riders on the Scarab. Shapes are in Minecraft model space and
keep the node they belong to, so turrets, wheels and legs can move with their animation.

Not every shape is solid. Halo marks some as phantoms: zones that act on whatever is inside them.
Each part therefore carries a ``zone``:

* ``solid``: a wall or floor;
* ``terrain``: only meets the ground. The Elephant drives on one big block (Bungie named it
  ``big_friggin_physics``) that players inside must never feel;
* ``carry``: "localizes physics", everything inside rides along with the object;
* ``lift``: "negates gravity", a gravity lift with its authored direction, speed and acceleration.
"""
from __future__ import annotations

import json
from itertools import combinations
from pathlib import Path
from typing import Any

import numpy as np

from converter.h3ek import space
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.tagfile import TagFile

SCHEMA = 1

#: id in the mod -> model tag in the kit
SOLID_MODELS: dict[str, str] = {
    "warthog": "objects/vehicles/warthog/warthog",
    "gauss_hog": "objects/vehicles/warthog/warthog",
    "mongoose": "objects/vehicles/mongoose/mongoose",
    "chopper": "objects/vehicles/brute_chopper/brute_chopper",
    "ghost": "objects/vehicles/ghost/ghost",
    "prowler": "objects/vehicles/mauler/mauler",
    "wraith": "objects/vehicles/wraith/wraith",
    "scorpion": "objects/vehicles/scorpion/scorpion",
    "banshee": "objects/vehicles/banshee/banshee",
    "hornet": "objects/vehicles/hornet/hornet",
    "shade": "objects/vehicles/shade/shade",
    "elephant": "objects/levels/multi/shrine/behemoth/behemoth",
    "phantom": "objects/vehicles/phantom/phantom",
    "pelican": "objects/vehicles/pelican/pelican",
    "scarab": "objects/giants/scarab/scarab",
    "gear_deployable_cover": "objects/equipment/instantcover/instantcover",
}

_SPHERE, _PILL, _BOX, _TRIANGLE, _POLYHEDRON, _MULTISPHERE, _LIST, _MOPP = 0, 1, 2, 3, 4, 5, 14, 15


def _r(values, digits: int = 5) -> list:
    return np.round(np.asarray(values, float), digits).tolist()


def lowest_point(render: TagFile) -> float:
    """Height of the undamaged model's lowest vertex: models stand on this, not on their origin."""
    geometry = render["render geometry"]
    raw, bounds = geometry["per mesh temporary"], geometry["compression info"][0]
    a, b = bounds["position bounds 0"], bounds["position bounds 1"]
    low, high = np.array([a[0], a[2], b[1]], float), np.array([a[1], b[0], b[2]], float)
    lowest = []
    for region in render["regions"]:
        # The first permutation is the intact one; the others are damage states and variants.
        for part in list(region["permutations"])[:1]:
            for i in range(part["mesh index"], part["mesh index"] + max(part["mesh count"], 0)):
                if not 0 <= i < len(raw) or not len(raw[i]["raw vertices"]):
                    continue
                at = np.asarray(raw[i]["raw vertices"].array()["position"], float).reshape(-1, 3)
                lowest.append(space.points(at * (high - low) + low)[:, 1].min())
    return float(min(lowest)) if lowest else 0.0


def grow(points: np.ndarray, radius: float) -> np.ndarray:
    """Moves every face out by ``radius``.

    Havok keeps a polyhedron's corners pulled in and puts the skin back when it collides. Halo's
    floors only meet the visible floor with that skin on: 5 cm of ankle otherwise.
    """
    if radius <= 0 or len(points) < 4:
        return points
    normals: list[np.ndarray] = []
    offsets: list[float] = []
    slack = max(1e-5, float(np.ptp(points, axis=0).max()) * 1e-4)
    for a, b, c in combinations(range(len(points)), 3):
        n = np.cross(points[b] - points[a], points[c] - points[a])
        length = np.linalg.norm(n)
        if length < 1e-9:
            continue
        n = n / length
        side = points @ n - points[a] @ n
        if side.min() < -slack and side.max() > slack:
            continue
        if side.max() > slack:
            n = -n
        d = float((points @ n).max())
        if not any(n @ m > 0.99999 and abs(d - e) < slack for m, e in zip(normals, offsets)):
            normals.append(n)
            offsets.append(d)
    if len(normals) < 4:
        return points
    faces, reach = np.array(normals), np.array(offsets)
    out = []
    for p in points:
        touching = faces[np.abs(faces @ p - reach) < slack * 2]
        push = np.linalg.lstsq(touching, np.full(len(touching), radius), rcond=None)[0]
        length = np.linalg.norm(push)
        # A needle-sharp corner is rounded off rather than drawn out to a spike.
        out.append(p + push * min(1.0, 3 * radius / length) if length > 0 else p)
    return np.array(out)


class HullReader:
    def __init__(self, physics: TagFile, render: TagFile) -> None:
        self.p = physics
        self.nodes = [n["name"] for n in render["nodes"]]
        self.bind = space.bind_pose(render["nodes"])
        self.materials = list(physics["materials"])
        self.markers = {g["name"]: list(g["markers"]) for g in render["marker groups"]}
        self._poly: list[np.ndarray] | None = None
        self.floor = lowest_point(render)

    def _polyhedra(self) -> list[np.ndarray]:
        if self._poly is None:
            four = [np.array([list(v["four vectors x"]) + [v["havok w four vectors x"]],
                              list(v["four vectors y"]) + [v["havok w four vectors y"]],
                              list(v["four vectors z"]) + [v["havok w four vectors z"]]]).T
                    for v in self.p["polyhedron four vectors"]]
            out, at = [], 0
            for poly in self.p["polyhedra"]:
                n = poly["four vectors size"]
                points = np.concatenate(four[at:at + n]) if n else np.zeros((0, 3))
                out.append(points[:poly["num vertices"]])
                at += n
            if at != len(four):
                raise ValueError(f"polyhedra use {at} of {len(four)} vertex groups")
            self._poly = out
        return self._poly

    def _transform(self, convex) -> tuple[np.ndarray, np.ndarray]:
        r = np.stack([convex["rotation i"], convex["rotation j"], convex["rotation k"]], axis=1)
        return r.astype(float), np.array(convex["translation"], float)

    def _shape(self, kind: int, index: int, out: list[dict[str, Any]]) -> None:
        if index < 0:
            return
        if kind in (_LIST, _MOPP):
            if kind == _MOPP:
                index = self.p["mopps"][index]["list"]
            lists = self.p["lists"]
            first = sum(lists[i]["child shapes size"] for i in range(index))
            for i in range(first, first + lists[index]["child shapes size"]):
                ref = self.p["list shapes"][i]["shape reference"]
                self._shape(ref["shape type"], ref["shape"], out)
            return
        if kind == _BOX:
            s = self.p["boxes"][index]
            radius = s["box shape"]["radius"]
            half = np.array(s["half extents"], float) + radius
            r, t = self._transform(s["convex transform shape"])
            corners = np.array([[x, y, z] for x in (-1, 1) for y in (-1, 1) for z in (-1, 1)]) * half
            out.append({"points": corners @ r.T + t, "base": s["base"]})
        elif kind == _POLYHEDRON:
            s = self.p["polyhedra"][index]
            out.append({"points": grow(self._polyhedra()[index], float(s["polyhedron shape"]["radius"])),
                        "base": s["base"]})
        elif kind == _SPHERE:
            s = self.p["spheres"][index]
            t = np.array(s["translate shape"]["translation"], float)
            out.append({"points": t[None], "base": s["base"], "round": s["sphere shape"]["radius"]})
        elif kind == _PILL:
            s = self.p["pills"][index]
            out.append({"points": np.array([s["bottom"], s["top"]], float), "base": s["base"],
                        "round": s["capsule shape"]["radius"]})
        elif kind == _TRIANGLE:
            s = self.p["triangles"][index]
            flat = np.array([s["point a"], s["point b"], s["point c"]], float)
            up = np.cross(flat[1] - flat[0], flat[2] - flat[0])
            up *= max(float(s["triangle shape"]["radius"]), 1e-3) / max(float(np.linalg.norm(up)), 1e-12)
            out.append({"points": np.concatenate([flat + up, flat - up]), "base": s["base"]})
        else:
            raise ValueError(f"unhandled shape type {kind}")

    def _zone(self, material) -> dict[str, Any]:
        index = material["phantom type"]
        # Some materials keep an index into a phantom list the model does not have; those are solid.
        if not 0 <= index < len(self.p["phantom types"]):
            # Tags last saved before collision groups existed simply lack the field.
            grouped = "proxy collision group" in material
            behemoth = grouped and material.option("proxy collision group") == "behemoth"
            return {"zone": "terrain" if behemoth else "solid"}
        phantom = self.p["phantom types"][index]
        flags = phantom.option("flags")
        if "localizes physics" in flags:
            return {"zone": "carry"}
        if not phantom["direction acc"] and not phantom["axis acc"]:
            return {"zone": "trigger"}
        lift: dict[str, Any] = {"zone": "lift", "ignores_vehicles": "ignores vehicles" in flags,
                                "ignores_people": "ignores bipeds" in flags, "ignores_loose": "ignores crates" in flags,
                                "floats": "negates gravity" in flags}
        # World units per second (squared): "direction" is along the lift, "axis" towards its centre line, or away from it.
        for ours, theirs in (("speed", "direction max vel"), ("acceleration", "direction acc"),
                             ("centre_speed", "axis max vel"), ("centre_acceleration", "axis acc")):
            lift[ours] = round(float(phantom[theirs]) * space.WU_TO_BLOCKS, 5)
        found = self.markers.get(phantom["marker name"])
        if found:
            marker = found[0]
            r, t = self.bind[marker["node index"]]
            lift["origin"] = _r(space.points(r @ np.array(marker["translation"], float) + t)[0])
            lift["direction"] = _r(space.vectors(r @ space.quat_matrix(marker["rotation"])[:, 0])[0])
        return lift

    def export(self, model_id: str, source: str) -> dict[str, Any]:
        parts = []
        for body in self.p["rigid bodies"]:
            shapes: list[dict[str, Any]] = []
            ref = body["shape reference"]
            self._shape(ref["shape type"], ref["shape"], shapes)
            node = body["node"]
            name = self.p["nodes"][node]["name"] if node >= 0 else None
            # Physics and render skeletons are separate lists; the node name is the join.
            at = self.nodes.index(name) if name in self.nodes else 0
            region = self.p["regions"][body["region"]]
            permutation = body["permutattion"]
            # A body without a node lives in the object's own space.
            r, t = self.bind[at] if node >= 0 else (np.eye(3), np.zeros(3))
            for s in shapes:
                material = self.materials[s["base"]["material"]]
                part = {
                    "node": self.nodes[at],
                    "name": s["base"]["name"],
                    "region": region["name"],
                    "permutation": region["permutations"][permutation]["name"]
                    if 0 <= permutation < len(region["permutations"]) else "",
                    "material": material["name"],
                    **self._zone(material),
                    "points": _r(space.points(s["points"] @ r.T + t)),
                }
                if s.get("round"):
                    part["round"] = round(float(s["round"]) * space.WU_TO_BLOCKS, 5)
                parts.append(part)
        solid = [np.asarray(p["points"]) for p in parts if p["zone"] == "solid"]
        everything = np.concatenate(solid) if solid else np.zeros((1, 3))
        return {"schema": SCHEMA, "id": model_id, "source": source, "lift": round(-self.floor, 5),
                "bounds": [_r(everything.min(0)), _r(everything.max(0))], "parts": parts}


def read_hull(kit: H3EKArchive, model_id: str, model_tag: str) -> dict[str, Any]:
    model = TagFile(kit.read(f"tags/{model_tag}.model"))
    physics, render = model["physics_model"], model["render model"]
    return HullReader(TagFile(kit.read(f"tags/{physics.path}.physics_model")),
                      TagFile(kit.read(f"tags/{render.path}.render_model"))).export(model_id, physics.path)


def export_hulls(kit: H3EKArchive, out_dir: Path, only: list[str] | None = None) -> list[str]:
    out_dir.mkdir(parents=True, exist_ok=True)
    done = []
    for model_id, tag in SOLID_MODELS.items():
        if only and model_id not in only:
            continue
        hull = read_hull(kit, model_id, tag)
        (out_dir / f"{model_id}.json").write_text(json.dumps(hull, separators=(",", ":")) + "\n", encoding="utf-8")
        done.append(model_id)
    return done
