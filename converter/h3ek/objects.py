"""What each kit object looks like in every rank: which armour pieces, which colours, which glow.

Halo keeps this in two places. The ``.model`` tag names *variants* (minor, captain, sniper, ...) and
the permutation each one puts in each region, with the damaged versions. The object tag (biped,
weapon, vehicle, ...) gives every variant its paint: up to four change colours, and the named
functions its materials listen to. ``describe`` joins both into one dictionary per object.
"""
from __future__ import annotations

from typing import Any, Callable

from converter.h3ek import functions, space
from converter.h3ek import dangles
from converter.h3ek.effects import KINDS
from converter.h3ek.tagfile import Struct, TagFile

EXTENSIONS = {"bipd": "biped", "weap": "weapon", "vehi": "vehicle", "gint": "giant", "proj": "projectile",
              "eqip": "equipment", "scen": "scenery", "bloc": "crate", "mach": "device_machine",
              "ctrl": "device_control", "crea": "creature"}
#: Permutation names that are not the untouched object.
BROKEN = ("damage", "destroy", "blown", "broken", "minor_d", "major_d", "medium_d", "wounded", "dead")
STATES = ("default", "minor", "medium", "major", "destroyed")


def object_struct(root: Struct) -> Struct:
    """The shared ``object`` part, however deep the tag type nests it."""
    s = root
    for _ in range(4):
        if "object" in s:
            return s["object"]
        for name in ("unit", "item", "device", "obje", "motor"):
            if name in s:
                s = s[name]
                break
        else:
            break
    raise KeyError("no object struct in tag")


def _whole(names: list[str]) -> str | None:
    """The permutation an untouched object shows when nothing selects one."""
    return next((n for n in names if not any(word in n for word in BROKEN)), None)


def _colours(obj: Struct) -> list[list[dict[str, Any]]]:
    out = []
    for channel in obj["change colors"]:
        rows = []
        for p in channel["initial permutations"]:
            rows.append({"variant": p["variant name"], "weight": p["weight"] or 1.0,
                         "lo": [round(float(c), 5) for c in p["color lower bound"]],
                         "hi": [round(float(c), 5) for c in p["color upper bound"]]})
        out.append(rows)
    return out


def _functions(obj: Struct) -> list[dict[str, Any]]:
    out = []
    for f in obj["functions"]:
        row: dict[str, Any] = {"in": f["import name"], "out": f["export name"]}
        for key, field in (("off", "turn off with"), ("scale", "scale by")):
            if f.get(field):
                row[key] = f[field]
        if f.get("min value"):
            row["min"] = f["min value"]
        default = f["default function"]
        data = bytes(default["data"]) if default and default.get("data") else b""
        if len(data) >= functions.HEADER:
            row["fn"] = functions.decode(data)
        out.append(row)
    return out


def variants(model: Struct, regions: dict[str, list[str]]) -> list[dict[str, Any]]:
    """Every variant with its final choice per region: ``[[permutation or None, weight, states]]``."""
    raw = list(model["variants"])

    def rows(variant: Struct, seen: tuple[int, ...] = ()) -> dict[str, list]:
        chosen: dict[str, list] = {}
        for region in variant["regions"]:
            name, options = region["region name"], []
            for p in region["permutations"]:
                states = {}
                for s in p["states"]:
                    if s["permutation name"] and s["state"] < len(STATES):
                        # What shows in a state while its shield is down has a name of its own.
                        name_of = "drained" if "unshielded" in (s.option("property flags") or ()) else STATES[s["state"]]
                        states[name_of] = s["permutation name"]
                options.append([p["permutation name"] or None, round(p["probability"], 4),
                                *([states] if states else [])])
            parent = region["parent variant"]
            if not options and 0 <= parent < len(raw) and parent not in seen:
                options = rows(raw[parent], (*seen, parent)).get(name, [])
            if options:
                chosen[name] = options
        return chosen

    out = []
    for i, v in enumerate(raw):
        picked = {k: o for k, o in rows(v, (i,)).items() if k in regions}
        entry: dict[str, Any] = {"name": v["name"], "value": round(i / (len(raw) - 1), 5) if len(raw) > 1 else 0.0,
                                 "regions": picked}
        attached = [{"at": o["parent marker"], "own": o["child marker"], "object": o["child object"].path,
                     "type": EXTENSIONS.get(o["child object"].group, o["child object"].group)}
                    for o in v["objects"] if o["child object"]]
        if attached:
            entry["objects"] = attached
        out.append(entry)
    return out


def attachments(obj: Struct) -> list[list[str]]:
    """What an object always carries: ``[kind, path, marker, value that drives it, second value]``."""
    return [[KINDS.get(a["type"].group, a["type"].group.strip()), a["type"].path, a["marker"], a["primary scale"],
             a["secondary scale"]] for a in obj["attachments"] if a["type"]]


def _device(root: Struct) -> dict[str, Any]:
    """How a machine runs or what its switch does: seconds from one end of its motion to the other, and whom it opens for."""
    how = root["device"]
    out: dict[str, Any] = {"way": ("door", "platform", "gear")[int(root.get("type") or 0)], "time": round(how["position transition time"], 4),
                           "ease": round(how["position acceleration time"], 4),
                           "near": round(how["automatic activation radius"] * space.WU_TO_BLOCKS, 4)}
    if root.get("door open time"):
        out["stay"] = round(root["door open time"], 4)
    for name, field in (("opens", "open (up)"), ("shuts", "close (down)")):
        if how[field]:
            out[name] = how[field].path
    if root.get("action string"):
        out["says"] = root["action string"]
    return out


def describe(read: Callable[[str], bytes], path: str, kind: str) -> dict[str, Any]:
    """``path`` without extension, ``kind`` the tag extension (``biped``, ``weapon``, ...)."""
    root = TagFile(read(f"tags/{path}.{kind}")).root
    obj = object_struct(root)
    out: dict[str, Any] = {"object": path, "type": kind}
    out["radius"] = round(obj["bounding radius"] * space.WU_TO_BLOCKS, 4)
    carried = attachments(obj) + dangles.worn(read, obj)
    if carried:
        out["attachments"] = carried
    colours, listening = _colours(obj), _functions(obj)
    if colours:
        out["colours"] = colours
    if listening:
        out["functions"] = listening
    model_ref = obj["model"]
    if not model_ref:
        return out
    model = TagFile(read(f"tags/{model_ref.path}.model")).root
    for key, field in (("shimmer", "shield impact parameter override"), ("shimmer_first", "1st person shield impact parameter override")):
        if model.get(field):  # models saved by older tools don't know it
            out[key] = model[field].path
    if model["render model"]:
        out["model"] = model["render model"].path
        render = TagFile(read(f"tags/{out['model']}.render_model")).root
        regions = {r["name"]: [p["name"] for p in r["permutations"]] for r in render["regions"]}
        whole = {name: _whole(names) for name, names in regions.items()}
        if not any(whole.values()):  # wreckage models have nothing but broken pieces
            whole = {name: names[0] if names else None for name, names in regions.items()}
        out["whole"] = whole
        out["variants"] = variants(model, regions)
        out["default"] = obj.get("default model variant") or (out["variants"][0]["name"] if out["variants"] else "")
    if model["animation"]:
        out["animation"] = model["animation"].path
    if model["physics_model"]:
        out["physics"] = model["physics_model"].path
    if kind == "crate":
        if obj["material effects"]:
            out["surfaces"] = obj["material effects"].path
        out["thrown"] = round(obj["acceleration scale"], 4)
    if kind in ("device_machine", "device_control"):
        out["device"] = _device(root)
    if kind == "weapon":
        hands, moves = {}, {}
        for who, row in zip(("spartan", "elite"), root["player interface"]["first person"]):
            if row["first person model"]:
                hands[who] = row["first person model"].path
            if row["first person animations"]:
                moves[who] = row["first person animations"].path
        if hands:
            out["first_person"] = hands
        if moves:
            out["first_person_animation"] = moves
        out["holds"] = [root["weapon class"], root["weapon name"]]
    if kind == "biped":
        out["hands"] = [root["unit"]["right_hand_node"], root["unit"]["left_hand_node"]]
    return out
