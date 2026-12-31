"""Guns, shots, blows and what they do to bodies, exactly as the kit has them.

Everything goes into one ``arms.json``. Structures keep the kit's own field names (small letters,
underscores), numbers keep the kit's units (world units, seconds, radians, Halo vitality) and anything
left at zero is left out, so the game reads the same data Halo's own simulation runs on:

* ``ids``        game id -> weapon
* ``weapons``    kit path -> triggers, barrels, magazines, heat, aim assist, melee
* ``rounds``     kit path of a projectile -> speed, gravity, guidance, fuse, what it does on each surface
* ``hurts``      kit path of a damage effect -> how much, of what kind, shove, camera kick
* ``shakes``     kit path of a damage response -> camera shake and rumble by itself
* ``bodies``     object -> vitality, shields, sections, targets and which solid shots can hit; for a vehicle also
                 its ``machine``: seats, cameras, how fast it aims and what drives it
* ``tracks``     where Halo's camera hangs behind something: rows of x, y, z and the angle it looks up at
* ``materials``  surface name -> parent, armour class
* ``armour``     two tables, the usual one and the one of the Tilt skull: damage kind -> armour class -> multiplier
* ``whose``      game id -> body and which variant of it
* ``effects``    effects that do more than show: which blows and shots come of them, and when
* ``rules``      movement, aiming, falling, grenades and difficulty
"""
from __future__ import annotations

import math
import re
from typing import Any

from converter.h3ek import objects
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.tagfile import Block, Struct, TagFile

#: Structures whose name says nothing: their fields belong to whoever holds them.
NAMELESS = {"your momma", "blah", "eh", "dirty whore", "base"}
LEFT_OUT = re.compile(r"runtime|unused|DO NOT USE|^object$|raw animation|new hud|predicted resources|message|msg|^private")
KINDS = {**objects.KINDS, **objects.EXTENSIONS, "bitm": "bitmap", "chdt": "chud_definition", "mode": "render_model",
         "jmad": "model_animation_graph", "hlmt": "model", "trak": "camera_track"}


def _key(name: str) -> str:
    return re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")


def plain(s: Struct) -> dict[str, Any]:
    """A tag structure as a dictionary without anything that is nothing."""
    out: dict[str, Any] = {}
    for name in s.keys():
        if LEFT_OUT.search(name):
            continue
        value = s[name]
        kind = s.definition.by_name[name].type
        if isinstance(value, Struct):
            inner = plain(value)
            if name in NAMELESS:
                out.update(inner)
            elif inner:
                out[_key(name)] = inner
            continue
        if isinstance(value, Block):
            rows = [plain(v) if isinstance(v, Struct) else v for v in value]
            if rows:
                out[_key(name)] = rows
            continue
        if isinstance(value, (bytes, bytearray, memoryview)):
            continue
        if "flags" in kind:
            value = [_key(o) for o in s.option(name)] if value else None
        elif "enum" in kind:
            value = _key(s.option(name))
        elif hasattr(value, "path"):
            value = f"{value.path}.{KINDS.get(value.group, value.group.strip())}" if value else None
        elif isinstance(value, float):
            value = float(f"{value:.6g}")
        elif isinstance(value, tuple):
            value = [float(f"{v:.6g}") if isinstance(v, float) else v for v in value]
            if not any(value):
                value = None
        elif "block index" in kind:
            value = None if value == 0 else value  # the first is what everything gets by default
        if value not in (None, 0, 0.0, ""):
            out[_key(name)] = value
    return out


class Armory:
    def __init__(self, kit: H3EKArchive) -> None:
        self.kit = kit
        self.weapons: dict[str, Any] = {}
        self.rounds: dict[str, Any] = {}
        self.hurts: dict[str, Any] = {}
        self.shakes: dict[str, Any] = {}
        self.bodies: dict[str, Any] = {}
        self.problems: list[str] = []
        self.solids: set[str] = set()

    def _root(self, path: str, kind: str) -> Struct | None:
        name = f"tags/{path}.{kind}"
        if name not in self.kit.entries:
            self.problems.append(f"{path}.{kind} is not in the kit")
            return None
        return TagFile(self.kit.read(name)).root

    def _follow(self, data: Any) -> None:
        """Reads whatever shots and blows a structure names."""
        if isinstance(data, dict):
            data = data.values()
        elif isinstance(data, str):
            path, _, kind = data.rpartition(".")
            if kind == "projectile" and path not in self.rounds:
                self.round(path)
            elif kind == "damage_effect" and path not in self.hurts:
                self.hurts[path] = {}
                root = self._root(path, kind)
                if root is not None:
                    self.hurts[path] = plain(root)
                    self._follow(self.hurts[path])
            elif kind == "damage_response_definition" and path not in self.shakes:
                self.shakes[path] = {}
                root = self._root(path, kind)
                if root is not None:
                    self.shakes[path] = plain(root)
            return
        elif not isinstance(data, list):
            return
        for v in data:
            self._follow(v)

    def effects(self, acting: dict[str, list[dict[str, Any]]]) -> dict[str, Any]:
        """What effects do by themselves, with the blows and shots that takes."""
        for row in (r for rows in acting.values() for r in rows):
            self._follow(f"{row['hurt']}.damage_effect" if "hurt" in row else f"{row['round']}.projectile")
        return acting

    def weapon(self, path: str) -> None:
        if path in self.weapons:
            return
        root = self._root(path, "weapon")
        if root is None:
            return
        self.weapons[path] = plain(root)
        surfaces = objects.object_struct(root).get("material effects")
        if surfaces:
            self.weapons[path]["surfaces"] = surfaces.path
        self._follow(self.weapons[path])

    def round(self, path: str) -> None:
        self.rounds[path] = {}
        root = self._root(path, "projectile")
        if root is None:
            return
        self.rounds[path] = plain(root)
        surfaces = objects.object_struct(root).get("material effects")
        if surfaces:
            self.rounds[path]["surfaces"] = surfaces.path
        self._follow(self.rounds[path])

    def body(self, path: str, kind: str) -> None:
        key = f"{path}.{kind}"
        if key in self.bodies:
            return
        root = self._root(path, kind)
        if root is None:
            return
        obj = objects.object_struct(root)
        if not obj["model"]:
            return
        model = TagFile(self.kit.read(f"tags/{obj['model'].path}.model")).root
        out: dict[str, Any] = {}
        info = model.get("new damage info")
        if info is not None and len(info):
            out["damage"] = plain(info[0])
        out["materials"] = [plain(m) for m in model["materials"]]
        # Things nobody touched since an early version of the kit lack some of what the others say.
        if obj.get("material effects"):
            out["surfaces"] = obj["material effects"].path
        if obj.get("collision damage"):
            out["knock"] = self._knock(obj["collision damage"].path)
        boost = root["unit"].get("boost") if "unit" in root else None
        if boost is not None and boost.get("boost collision damage"):
            out["boost_knock"] = self._knock(boost["boost collision damage"].path)
        if kind in ("biped", "creature"):
            out["unit"] = self._unit(root)
        if kind == "creature":
            # What its touch does to somebody bare, and to somebody with a shield.
            for what, name in (("bite", "impact damage"), ("zap", "impact shield damage")):
                if root[name]:
                    out["unit"][what] = f"{root[name].path}.damage_effect"
        elif kind == "equipment":
            out["gear"] = plain(root)
            out["gear"].update(self._zones(model))
        elif kind == "vehicle":
            out["machine"] = {k: v for k, v in plain(root).items() if k != "havok_vehicle_physics"}
        if model["render model"]:
            out["model"] = model["render model"].path
        if model.get("animation"):
            out["graph"] = model["animation"].path
        if model.get("targets") is not None and len(model["targets"]):
            out["targets"] = [plain(t) for t in model["targets"]]
        if model.get("collision model"):
            out["solid"] = model["collision model"].path
            self.solids.add(out["solid"])
            solid = {r["name"]: [p["name"] for p in r["permutations"]] for r in
                     self._root(out["solid"], "collision_model")["regions"]}
            out["whole"] = {name: "default" if "default" in options else options[0] for name, options in solid.items() if options}
            out["variants"] = {v["name"]: worn for v in objects.variants(model, solid) if (worn := self._worn(v, solid))}
        self.bodies[key] = out
        self._follow([out.get("damage"), out.get("unit"), out.get("gear")])

    def _zones(self, model: Struct) -> dict[str, Any]:
        """The volumes around a thing in which something happens to whoever is there: lifts, healing, pushing aside."""
        if not model["physics_model"]:
            return {}
        root = self._root(model["physics_model"].path, "physics_model")
        kinds = [plain(t) for t in root["phantom types"]]
        out = []
        under = []
        for shape, key in (("sphere", "spheres"), ("pill", "pills")):
            for s in root[key]:
                flat = plain(s)
                row = {"shape": shape, "name": flat.get("name", "")}
                if shape == "sphere":
                    row["radius"] = flat["sphere_shape"]["radius"]
                else:
                    row["radius"] = flat["capsule_shape"]["radius"]
                    row["from"], row["to"] = flat.get("bottom", [0.0] * 3), flat.get("top", [0.0] * 3)
                    if not kinds:
                        under.append(min(row["from"][2], row["to"][2]) - row["radius"])
                out.append(row)
        for s in root["polyhedra"]:
            flat = plain(s)
            if not flat.get("name", "").startswith("shield"):
                under.append(flat.get("aabb_center", [0.0] * 3)[2] - flat["aabb_half_extents"][2])
        # How far below its origin it touches the ground.
        rest = {"stands": round(-min(under), 5)} if under else {}
        return {**rest, "zones": out, "zone_kinds": kinds} if kinds else rest

    def _knock(self, path: str) -> dict[str, Any]:
        """What running into things does. ``game`` is for what machines do to others, ``abs`` for any sudden stop:
        from which change of speed on it hurts, at which it hurts most, and how much of the damage that is."""
        usual = self._root("globals/collision_damage/default", "collision_damage")
        own = self._root(path, "collision_damage")
        out: dict[str, Any] = {"scale": own["Apply collision damage scale"], "friends": own["Friendly apply collision damage scale"]}
        for part in ("game", "abs"):
            row = []
            for what in ("acc", "scale"):
                for end in ("min", "max"):
                    key = f"{end} {part} {what} (default)"
                    row.append(round(own[key] or usual[key], 4))
            out[part] = row
        return out

    @staticmethod
    def _unit(root: Struct) -> dict[str, Any]:
        """How big a creature is and how it moves, throws and lands."""
        own = {k: v for k, v in plain(root).items() if isinstance(v, (int, float)) and not isinstance(v, bool)}
        unit = plain(root["unit"]) if "unit" in root else {}
        own.update({k: unit[k] for k in ("grenade_velocity", "grenade_count", "camera_field_of_view") if k in unit})
        own.update({k: v for k, v in unit.items() if isinstance(v, str) and v.endswith(".damage_effect")})
        body = plain(root["physics"])
        own.update({k: body[k] for k in ("height_standing", "height_crouching", "radius", "mass") if k in body})
        own.update({k: unit[k] for k in ("aiming_velocity_maximum", "aiming_acceleration_maximum") if k in unit})
        if "flying_physics" in body:
            own["flight"] = body["flying_physics"]
        if "centered_at_origin" in body.get("flags", ()):
            own["centred"] = 1  # its place in the world is the middle of it, not where it stands
        return own

    @staticmethod
    def _worn(variant: dict[str, Any], solid: dict[str, list[str]]) -> dict[str, Any]:
        """Which solid pieces a variant has, by region: a permutation, or one for each state of damage."""
        out: dict[str, Any] = {}
        for region, options in variant["regions"].items():
            name, _weight, *states = options[0]
            row = {k: v for k, v in (states[0] if states else {}).items() if v in solid[region]}
            if name is None or name in solid[region]:
                row["whole"] = name or ""  # nothing at all when the variant leaves it off
            if row:
                out[region] = row
        return out

    def globals(self) -> dict[str, Any]:
        root = TagFile(self.kit.read("tags/globals/globals.globals")).root
        materials = {}
        for m in root["materials"]:
            row = {"parent": m["parent name"]} if m["parent name"] else {}
            for key in ("general armor", "specific armor"):
                if m[key]:
                    row[_key(key)] = m[key]
            row.update(plain(m["physics properties"]))
            if m["material effects"]:
                row["effects"] = m["material effects"].path
            if m.option("flags"):
                row["flags"] = [_key(f) for f in m.option("flags")]
            materials[m["name"]] = row
        # The first table is the one the game is played by; the second is for its Tilt skull, under which whoever
        # withstands something hardly feels it any more.
        armour = [{g["name"]: {a["name"]: round(a["damage multiplier"], 4) for a in g["armor modifiers"]}
                   for g in root["damage table"][i]["damage groups"]} for i in range(2)]
        rules = {"aiming": plain(root["player control"][0]), "moving": plain(root["@player information"][0]),
                 "falling": plain(root["falling damage"][0]), "camera": plain(root["camera"][0]),
                 "grenades": [plain(g) for g in root["grenades"]], "difficulty": plain(root["difficulty"][0])}
        rules["knock"] = {"hurt": "globals/collision_damage/collision.damage_effect"}
        self._follow([rules["falling"], rules["grenades"], rules["knock"]["hurt"]])
        return {"materials": materials, "armour": armour, "rules": rules}


def tracks(kit: H3EKArchive) -> dict[str, list[list[float]]]:
    """Every camera path of the kit, from looking straight up to straight down or back."""
    out = {}
    for name in kit.entries:
        if name.endswith(".camera_track"):
            rows = []
            for point in TagFile(kit.read(name)).root["control points"]:
                x, y, z, w = point["orientation"]
                up = math.asin(max(-1.0, min(1.0, 2.0 * (z * x - w * y))))
                rows.append([round(v, 5) for v in (*point["position"], up)])
            out[name.removeprefix("tags/").rpartition(".")[0]] = sorted(rows, key=lambda r: r[3])
    return out


def build(kit: H3EKArchive, entries: dict[str, tuple[str, str, str]],
          acting: dict[str, list[dict[str, Any]]] | None = None) -> tuple[dict[str, Any], Armory]:
    """The whole armoury: every gun of the game's own objects, and what each of its bodies is made of."""
    a = Armory(kit)
    rest = a.globals()
    ids = {name: path for name, (path, kind, _v) in entries.items() if kind == "weapon"}
    for name in kit.entries:
        path, _, kind = name.removeprefix("tags/").rpartition(".")
        if kind == "weapon" and path.startswith(("objects/weapons/", "objects/vehicles/", "objects/giants/", "objects/characters/",
                                                       "objects/equipment/", "objects/levels/multi/shrine/behemoth/")):
            a.weapon(path)
    for path, kind, _v in entries.values():
        if kind == "projectile" and path not in a.rounds:
            a.round(path)
        if kind in ("biped", "vehicle", "giant", "creature", "equipment", "scenery", "crate", "device_machine"):
            a.body(path, kind)
    done = a.effects(acting or {})
    whose = {name: [f"{path}.{kind}", variant] for name, (path, kind, variant) in entries.items()
             if f"{path}.{kind}" in a.bodies}
    return {"ids": ids, "whose": whose, "weapons": a.weapons, "rounds": a.rounds, "hurts": a.hurts, "shakes": a.shakes, "bodies": a.bodies,
            "effects": done, "tracks": tracks(kit), **rest}, a
