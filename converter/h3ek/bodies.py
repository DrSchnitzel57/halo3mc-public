"""How things fall: Halo's physics models, for the dead and for what breaks off.

``bodies.json`` holds one entry per ``.physics_model`` the game can throw about. A ragdoll is a set of
solid bodies, each hanging on one node of the skeleton, and the joints between them:

* ``bodies``  node, kilograms, damping, surface and shapes; a shape is ``[radius, x, y, z, ...]`` with one
  point for a ball, two for a pill and more for a solid with corners;
* ``joints``  the two bodies, where the joint sits in each node (``pa``, ``pb``) and how it is turned there
  (``fa``, ``fb``: forward, left, up as columns), limits in degrees, and how strongly the dying hold on.

Joints of shoulders, hips and necks swing: their forward runs along the limb and twists between the first
two limits, may lean ``cone`` away from where it is held, and no further than ``plane`` towards the left.
Elbows and knees turn about their up. (Read off the poses in the animation graphs: knees and elbows of
every species stay on the bent side of their limits only this way round.)

Everything is in the mod's own axes and blocks, inside the node, so any pose of the skeleton places it.
"""
from __future__ import annotations

from typing import Any

import numpy as np

from converter.h3ek import space
from converter.h3ek.hulls import HullReader
from converter.h3ek.tagfile import Struct, TagFile

#: Torque in kilograms, world units and seconds to blocks.
_TORQUE = space.WU_TO_BLOCKS ** 2
#: What flesh weighs where the kit leaves it to the game, by the volume of its shapes (a Marine's own).
_DENSITY = 200.0 / 0.004759


def _r(values, digits: int = 5) -> list:
    return np.round(np.asarray(values, float), digits).ravel().tolist()


def _volumes(p: TagFile, kind: int, index: int) -> float:
    """What the shapes of one body fill, as the kit weighs them."""
    names = {0: "spheres", 1: "pills", 2: "boxes", 3: "triangles", 4: "polyhedra"}
    if kind in (14, 15):
        if kind == 15:
            index = p["mopps"][index]["list"]
        first = sum(p["lists"][i]["child shapes size"] for i in range(index))
        total = 0.0
        for i in range(first, first + p["lists"][index]["child shapes size"]):
            ref = p["list shapes"][i]["shape reference"]
            total += _volumes(p, ref["shape type"], ref["shape"])
        return total
    base = p[names[kind]][index]["base"]
    return float(base["volume "]) * (float(base["relative mass scale"]) or 1.0)


def _frame(c: Struct, side: str) -> list[float]:
    axes = [space.vectors(c[f"{side} {k}"])[0] for k in ("forward", "left", "up")]
    return _r(np.stack(axes, axis=0))


def _motor(p: TagFile, motor: Struct) -> list[float]:
    """Strongest and weakest torque, how quickly it closes in, damping."""
    index = motor["index"]
    if motor["motor type"] == 0 or not 0 <= index < len(p["position motors"]):
        return []
    m = p["position motors"][index]
    return [round(float(m["maximum force"]) * _TORQUE, 4), round(float(m["minimum force"]) * _TORQUE, 4),
            round(float(m["tau"]), 4), round(float(m["damping"]), 4)]


def describe(physics: TagFile, render: TagFile) -> dict[str, Any]:
    reader = HullReader(physics, render)
    names = [n["name"] for n in physics["nodes"]]
    rows, volumes, of_node = [], [], {}
    for body in physics["rigid bodies"]:
        shapes: list[dict[str, Any]] = []
        ref = body["shape reference"]
        reader._shape(ref["shape type"], ref["shape"], shapes)
        solid = [s for s in shapes if reader._zone(reader.materials[s["base"]["material"]])["zone"] in ("solid", "terrain")]
        if not solid or body.option("motion type") in ("keyframed", "fixed"):
            continue
        node = body["node"]
        if node >= 0:
            of_node.setdefault(node, len(rows))
        region = physics["regions"][body["region"]]
        kinds = region["permutations"]
        rows.append({
            "node": names[node] if node >= 0 else "",
            "region": region["name"],
            "permutation": kinds[body["permutattion"]]["name"] if 0 <= body["permutattion"] < len(kinds) else "",
            "material": reader.materials[solid[0]["base"]["material"]]["name"],
            "linear": round(float(body["linear damping"]), 4), "angular": round(float(body["angular damping"]), 4),
            "shapes": [[round(float(s.get("round", 0.0)) * space.WU_TO_BLOCKS, 5), *_r(space.points(s["points"]))]
                       for s in solid]})
        volumes.append(_volumes(physics, ref["shape type"], ref["shape"]))
    mass = float(physics["mass"])
    whole = sum(volumes) or 1.0
    if mass <= 0.0:
        mass = whole * _DENSITY if len(rows) > 1 else 0.0
    for row, volume in zip(rows, volumes):
        if mass > 0.0:
            row["mass"] = round(mass * volume / whole, 4)
    out: dict[str, Any] = {"mass": round(mass, 2), "bodies": rows}
    motors: dict[tuple[int, int], list] = {}
    for edge in physics["node edges"]:
        for c in edge["constraints"]:
            held: list[list[float]] = []
            for m in c["ragdoll motors"]:
                held = [_motor(physics, m[k]) for k in ("twist motor", "cone motor", "plane motor")]
            for m in c["limited hinge motors"]:
                held = [_motor(physics, m["motor"])]
            motors[c["type"], c["index"]] = held
    joints = []
    for kind, block, limits in ((2, "ragdoll constraints", ("min twist", "max twist", "max cone", "min plane", "max plane")),
                                (1, "limited hinge constraints", ("limit min angle", "limit max angle")),
                                (0, "hinge constraints", ()), (3, "ball and socket constraints", ())):
        for i, joint in enumerate(physics[block]):
            c = joint["constraint bodies"]
            a, b = of_node.get(c["node a"]), of_node.get(c["node b"])
            if a is None or b is None or a == b:
                continue
            row = {"kind": ("free hinge", "hinge", "swing", "ball")[kind], "a": a, "b": b,
                   "fa": _frame(c, "a"), "pa": _r(space.points(c["a position"])),
                   "fb": _frame(c, "b"), "pb": _r(space.points(c["b position"]))}
            if limits:
                row["limits"] = [round(float(joint[k]), 3) for k in limits]
            rubs = float(joint.get("max friciton torque", 0.0) or joint.get("limit friction", 0.0) or 0.0)
            if rubs:
                row["rubs"] = round(rubs * _TORQUE, 4)
            if any(motors.get((kind, i), ())):
                row["motors"] = motors[kind, i]
            joints.append(row)
    if joints:
        out["joints"] = joints
    return out
