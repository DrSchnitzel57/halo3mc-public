"""How each vehicle drives, from Bungie's own vehicle tags.

One JSON per vehicle in blocks, kilograms, radians and seconds: where its tyres and anti-gravity
pads touch the world, how hard each holds and grips, and the authored steering, speed and engine
numbers. What a body weighs is worked out when a map is built, so the kit's own files leave it at
zero; those few numbers are listed here.
"""
from __future__ import annotations

import json
import math
from pathlib import Path
from typing import Any

import numpy as np

from converter.h3ek import files, space
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.tagfile import TagFile

SCHEMA = 1
S = space.WU_TO_BLOCKS

#: id in the mod -> vehicle tag in the kit
VEHICLES: dict[str, str] = {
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
    "elephant": "objects/levels/multi/shrine/behemoth/behemoth",
}

#: kilograms, centre of mass on the model, inertia about it, and how soon it stops turning, as built maps have them
BUILT: dict[str, tuple[float, list[float], list[float], float]] = {
    "warthog": (3322.05, [0.0, 0.91504, -0.40497], [8885.37, 10043.38, 2390.87], 0.65),
    "mongoose": (464.84, [0.0, 0.61486, -0.15528], [323.15, 344.37, 82.03], 1.1),
    "chopper": (6437.13, [0.0, 0.95172, -1.03782], [15181.96, 14717.57, 4957.29], 1.05),
    "ghost": (1078.74, [0.0, 0.42148, -0.96], [1019.38, 1095.44, 311.17], 1.05),
    "prowler": (7292.77, [0.0, 0.94227, 0.62171], [13016.4, 14840.69, 4961.16], 1.1),
    "wraith": (43835.33, [0.0, 1.12804, 1.29288], [284202.05, 351488.67, 102379.41], 0.05),
    "scorpion": (25258.71, [0.0, 1.35818, 0.53528], [163289.58, 203466.69, 61926.67], 0.05),
    "banshee": (2780.52, [0.0, 1.94851, 0.46071], [4106.29, 5180.72, 2886.47], 0.05),
    "hornet": (5782.71, [0.0, 2.07222, -0.55018], [19456.15, 22305.54, 19438.81], 0.75),
    "elephant": (80000.01, [0.0, 5.12166, 0.13801], [4235918.84, 4880028.48, 1492795.48], 0.05),
}
BUILT["gauss_hog"] = BUILT["warthog"]

# Friction point flags, in the kit's order.
_POWERED, _FRONT_TURN, _REAR_TURN, _EBRAKE = 2, 4, 8, 16


def _r(v, n: int = 5):
    return np.round(np.asarray(v, float), n).tolist()


def read_vehicle(kit: H3EKArchive, model_id: str, tag: str) -> dict[str, Any]:
    mass, centre, inertia, damping = BUILT[model_id]
    vehicle = TagFile(kit.read(f"tags/{tag}.vehicle"))
    model = TagFile(kit.read(f"tags/{tag}.model"))
    render = TagFile(kit.read(f"tags/{model['render model'].path}.render_model"))
    bind = space.bind_pose(render["nodes"])
    markers = {g["name"]: list(g["markers"])[0] for g in render["marker groups"] if len(g["markers"])}
    havok = vehicle["havok vehicle physics"]

    def at(name: str) -> list[float]:
        m = markers[name]
        r, t = bind[m["node index"]]
        return _r(space.points(r @ np.array(m["translation"], float) + t)[0])

    kind, control = "", {}
    for name, rows in vehicle["physics types"].to_dict().items():
        if isinstance(rows, list) and rows:
            kind, control = name.removeprefix("type-"), _plain(rows[0])
    wheels = [{"at": at(p["marker name"]), "radius": _b(p["radius"]), "share": round(p["fraction of total mass"], 4),
               "powered": bool(p["flags"] & _POWERED), "steers": bool(p["flags"] & _FRONT_TURN),
               "rear_steers": bool(p["flags"] & _REAR_TURN), "ebrake": bool(p["flags"] & _EBRAKE),
               "slip": _b(p["moving friction velocity diff"]), "ebrake_slip": _b(p["e-brake moving friction vel diff"])}
              for p in havok["friction points"]]
    pads = [{"at": at(p["marker name"]), "radius": _b(p["radius"]), "strength": round(p["antigrav strength"], 4),
             "offset": _b(p["antigrav offset"]), "height": _b(p["antigrav height"]),
             "damp": round(p["antigrav damp factor"], 4)}
            for p in havok["anti gravity points"]]
    return {
        "schema": SCHEMA, "id": model_id, "source": tag, "kind": kind,
        "mass": mass, "centre_of_mass": centre, "inertia": inertia, "angular_damping": damping,
        "wheels": wheels, "pads": pads,
        "ground": {"friction": round(havok["ground friction"], 4), "depth": _b(havok["ground depth"]),
                   "damp": round(havok["ground damp factor"], 4),
                   "moving_friction": round(havok["ground moving friction"], 5),
                   "most_normal": round(havok["maximum normal force contribution"], 4)},
        "bank_lift": round(havok["anti_gravity_bank_lift"], 4),
        "control": control,
    }


def _b(value: float) -> float:
    return round(float(value) * S, 5)


#: control fields measured in world units (per second, or per second squared)
_LENGTHS = ("speed", "slide", "acceleration", "deceleration", "circumferance", "pivot length")
_NOT_LENGTHS = ("exponent", "bank", "engine speed", "gravity engine", "differential", "turn acceleration", "angular")


def _plain(row: dict[str, Any]) -> dict[str, Any]:
    out: dict[str, Any] = {}
    for key, value in row.items():
        name = key.replace(" ", "_").replace("(", "").replace(")", "").replace(".", "")
        if isinstance(value, dict):
            if (nested := _plain(value)):
                out[name] = nested
        elif isinstance(value, list):
            rows = [_plain(v) for v in value if isinstance(v, dict)]
            if rows:
                out[name] = rows
        elif isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value) or value == 0:
            continue
        elif any(k in key for k in _LENGTHS) and not any(k in key for k in _NOT_LENGTHS):
            out[name] = round(value * S, 5)
        else:
            out[name] = round(value, 5)
    return out


def export_vehicles(kit: H3EKArchive, out_dir: Path) -> None:
    out_dir.mkdir(parents=True, exist_ok=True)
    for model_id, tag in VEHICLES.items():
        files.put(out_dir / f"{model_id}.json", json.dumps(read_vehicle(kit, model_id, tag), separators=(",", ":")))
