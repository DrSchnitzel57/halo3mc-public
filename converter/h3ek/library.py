"""Builds the game's model library from the kit: ``python -m converter.h3ek.library``.

Writes these under ``assets/halo3mc/halo``:

* ``objects.json``  every object the game can show, with its ranks, paint and glow (``objects.py``)
* ``arms.json``  guns, shots, blows and bodies (``armory.py``)
* ``bodies.json``  how the dead and the broken fall (``bodies.py``)
* ``minds.json``  how everybody fights, and what they say (``minds.py``)
* ``crews.json``  who stands where aboard a Scarab (``crews.py``)
* ``camps.json``  Bungie's own camps, wrecks and gun positions (``camps.py``)
* ``widgets.json``  the cloth of flags, antennas and the wall around a hill (``dangles.py``)
* ``menu.json``  Halo 3's main menu: its scene, its camera flights and its lobbies (``stage.py``)
* ``films/<name>``  Halo's own cutscenes (``films.py``)
* ``sky.json``  the pictures and the air of Halo's skies (``sky.py``)
* ``hulls/<id>.json`` and ``vehicles/<id>.json``  what things are solid as, and how the vehicles drive (``hulls.py``, ``vehicles.py``)
* ``solids/<kit path>.json``  what shots can hit of each body (``solids.py``)
* ``models/<kit path>.hkm``  one file per render model (``models.py``)
* ``animations/<kit path>.hka``  one file per animation graph (``animations.py``)
* ``effects/<kit path>.<kind>.json``  one file per effect, particle, trail, ... (``effects.py``)
* ``sounds/<kit path>.hks``  one file per sound, with ``<path>.loop.json`` for those that go on (``sounds.py``)
* ``hud.json`` and ``fonts.hkf``  Halo's HUD and its letters (``hud.py``)
* ``textures/<kit path>.h3tx``  one file per bitmap those materials use (``bitmaps.py``)

``ENTRIES`` maps the game's own ids to a kit object and, where an id is one rank, its variant.
Existing files are kept unless ``--force`` is given, so an interrupted run carries on.
"""
from __future__ import annotations

import argparse
import collections
import json
import os
import sys
import time
from concurrent.futures import ProcessPoolExecutor, ThreadPoolExecutor
from pathlib import Path
from typing import Any

import numpy as np

from converter.h3ek import air, animations, armory, bitmaps, bodies, camps, crews, dangles, deck, effects, files, films, hud, hulls, journeys, levels, maps, matches, minds, missions, models, objects, screens, sky, solids, sounds, stage, tether, vehicles, waters, wreck
from converter.h3ek.archive import H3EKArchive, H3EKFolder, NotInKit, open_kit
from converter.h3ek.materials import ShaderLibrary
from converter.h3ek.tagfile import TagFile

#: The large files of the kit that are needed; everything small is taken whole.
HEAVY = Path(__file__).with_name("heavy.txt")
HEAVY_KINDS = ("bitmap", "sound", "scenario_lightmap_bsp_data", "scenario_structure_bsp", "fsb", "bin")
#: Pictures taken in the game, for the lobby and other lists; never committed.
PHOTOS = Path("data/photos")
#: Maps that come with the mod itself; all the others lie beside it, and so does each campaign level.
HOME = ("guardian", "the_pit", "valhalla", "last_resort", *maps.ROOMS)
CHAR, WEAP, VEHI = "objects/characters/", "objects/weapons/", "objects/vehicles/"


def _same(folder: str, name: str) -> str:
    return f"{folder}{name}/{name.rsplit('/', 1)[-1]}"


#: game id -> (kit object, tag type, variant or "")
ENTRIES: dict[str, tuple[str, str, str]] = {
    "masterchief": (_same(CHAR, "masterchief"), "biped", ""),
    "player_spartan": (CHAR + "masterchief/mp_masterchief/mp_masterchief", "biped", ""),
    "player_elite": (CHAR + "elite/mp_elite/mp_elite", "biped", ""),
    "hunter": (_same(CHAR, "hunter"), "biped", ""),
    "drone": (_same(CHAR, "bugger"), "biped", ""),
    "sentinel": (_same(CHAR, "sentinel_aggressor"), "biped", ""),
    "monitor": (_same(CHAR, "monitor"), "biped", ""),
    "guilty_spark": (_same(CHAR, "monitor"), "biped", "monitor_combat"),
    "odst": (_same(CHAR, "odst"), "biped", ""),
    "arbiter": (_same(CHAR, "dervish"), "biped", ""),
    "dervish": (_same(CHAR, "dervish"), "biped", ""),
    "flood_combat_elite": (_same(CHAR, "floodcombat_elite"), "biped", "standard_fce"),
    "flood_combat_brute": (_same(CHAR, "floodcombat_brute"), "biped", ""),
    "flood_infection": (_same(CHAR, "flood_infection"), "creature", ""),
    "flood_carrier": (_same(CHAR, "floodcarrier"), "biped", ""),
    "flood_pure_stalker": (_same(CHAR, "flood_stalker"), "biped", ""),
    "flood_pure_ranged": (_same(CHAR, "flood_ranged"), "biped", ""),
    "flood_pure_tank": (_same(CHAR, "flood_tank"), "biped", ""),
    "scarab": ("objects/giants/scarab/scarab", "giant", "default"),
    "scarab_main_turret": ("objects/giants/scarab/turrets/main_turret/main_turret", "vehicle", ""),
    "scarab_engine_shield": ("objects/giants/scarab/engine_inner_shield/engine_inner_shield", "scenery", ""),
    "elephant": ("objects/levels/multi/shrine/behemoth/behemoth", "vehicle", ""),
}
ENTRIES.update({f"flood{s}": (_same(CHAR, "floodcombat_human"), "biped", "standard_fch") for s in ("", "_combat_human")})
ENTRIES.update({i: (_same(CHAR, "grunt"), "biped", v) for i, v in {
    "grunt": "minor", "grunt_major": "major", "grunt_ultra": "ultra", "grunt_heavy": "heavy",
    "grunt_specops": "spec_ops"}.items()})
ENTRIES.update({i: (_same(CHAR, "jackal"), "biped", v) for i, v in {
    "jackal": "minor", "jackal_major": "major", "jackal_sniper": "sniper"}.items()})
ENTRIES.update({i: (_same(CHAR, "elite"), "biped", v) for i, v in {
    "elite": "minor_scl", "elite_major": "major_scl", "elite_specops": "spec_ops_scl",
    "elite_stealth": "stealth_scl", "elite_specops_commander": "soc"}.items()})
ENTRIES.update({f"brute{'_' + i if i else ''}": (_same(CHAR, "brute"), "biped", v) for i, v in {
    "": "minor", "major": "major", "ultra": "ultra", "captain": "captain", "captain_major": "captain_major",
    "captain_ultra": "captain_ultra", "stalker": "stalker", "bodyguard": "bodyguard", "jumppack": "jumppack",
    "chieftain": "chieftain_armor", "chieftain_weapon": "chieftain_weapon"}.items()})
ENTRIES.update({i: (_same(CHAR, "marine"), "biped", v) for i, v in {"marine": "ma1", "marine_sgt": "sg1"}.items()})
ENTRIES.update({i: (_same(WEAP, p), "weapon", "") for i, p in {
    "assault_rifle": "rifle/assault_rifle", "battle_rifle": "rifle/battle_rifle", "smg": "rifle/smg",
    "smg_silenced": "rifle/smg_silenced", "shotgun": "rifle/shotgun", "sniper_rifle": "rifle/sniper_rifle",
    "plasma_rifle": "rifle/plasma_rifle", "plasma_rifle_red": "rifle/plasma_rifle_red",
    "spiker": "rifle/spike_rifle", "carbine": "rifle/covenant_carbine", "beam_rifle": "rifle/beam_rifle",
    "magnum": "pistol/magnum", "automag": "pistol/automag", "plasma_pistol": "pistol/plasma_pistol",
    "mauler": "pistol/excavator", "needler": "pistol/needler", "energy_sword": "melee/energy_blade",
    "gravity_hammer": "melee/gravity_hammer", "spartan_laser": "support_high/spartan_laser",
    "rocket_launcher": "support_high/rocket_launcher", "fuel_rod_gun": "support_high/flak_cannon",
    "brute_shot": "support_low/brute_shot", "sentinel_gun": "support_low/sentinel_gun",
    "flag": "multiplayer/flag", "oddball": "multiplayer/ball", "assault_bomb": "multiplayer/assault_bomb",
    "missile_pod": "turret/missile_pod", "flamethrower": "turret/flamethrower",
    "machinegun_turret": "turret/machinegun_turret", "plasma_cannon": "turret/plasma_cannon"}.items()})
ENTRIES.update({i: (_same(VEHI, p), "vehicle", v) for i, (p, v) in {
    "warthog": ("warthog", "default"), "gauss_hog": ("warthog", "gauss"), "mongoose": ("mongoose", ""),
    "scorpion": ("scorpion", ""), "hornet": ("hornet", ""), "ghost": ("ghost", ""), "banshee": ("banshee", ""),
    "wraith": ("wraith", ""), "chopper": ("brute_chopper", ""), "prowler": ("mauler", ""), "shade": ("shade", ""),
    "phantom": ("phantom", ""), "pelican": ("pelican", "attack"), "drop_pod": ("insertion_pod", ""),
    "gauss_turret": ("warthog/turrets/gauss", ""), "scorpion_turret": ("scorpion/turrets/cannon", ""),
    "scorpion_anti_infantry": ("scorpion/turrets/anti_infantry", ""),
    "wraith_turret": ("wraith/turrets/mortar", ""), "wraith_anti_infantry": ("wraith/turrets/anti_infantry", ""),
    "wraith_anti_air": ("wraith/turrets/anti_air", ""), "prowler_turret": ("mauler/anti_infantry", ""),
    "phantom_chin_gun": ("phantom/turrets/chin_gun", ""),
    }.items()})
ENTRIES["elephant_turret"] = ("objects/levels/multi/shrine/behemoth/behemoth_turret", "vehicle", "")
ENTRIES.update({i: (WEAP + p, "projectile", "") for i, p in {
    "frag_grenade": "grenade/frag_grenade/frag_grenade", "plasma_grenade": "grenade/plasma_grenade/plasma_grenade",
    "spike_grenade": "grenade/claymore_grenade/claymore_grenade",
    "firebomb_grenade": "grenade/firebomb_grenade/projectiles/firebomb_grenade",
    "projectile_rocket": "support_high/rocket_launcher/projectiles/rocket",
    "projectile_flak_bolt": "support_high/flak_cannon/projectiles/flak_bolt/flak_bolt",
    "projectile_brute_shot_grenade": "support_low/brute_shot/projectiles/grenade/grenade",
    "projectile_needler_shard": "pistol/needler/projectiles/needler_shard/needler_shard",
    "projectile_missile_pod": "turret/missile_pod/projectiles/missile_pod_missile"}.items()})
ENTRIES.update({i: (_same(VEHI, p), "scenery", "") for i, p in {
    "longsword": "longsword", "cruiser": "cov_cruiser", "gravity_throne": "gravity_throne"}.items()})
ENTRIES.update({f"{i}_mounted": (_same(WEAP + "turret/", i), "vehicle", "") for i in (
    "missile_pod", "machinegun_turret", "plasma_cannon")})
ENTRIES["cortana"] = (_same(CHAR, "cortana"), "biped", "")
ENTRIES["projectile_hornet_missile"] = (VEHI + "hornet/weapon/hornet_missile", "projectile", "")
EQUIPMENT = {"bubbleshield": "bubbleshield", "gravlift": "gravlift", "powerdrain": "powerdrain",
             "regenerator": "regenerator", "trip_mine": "tripmine", "radar_jammer": "jammer",
             "deployable_cover": "instantcover", "auto_turret": "autoturret", "flare": "superflare",
             "active_camo": "invisibility", "invincibility": "invincibility"}
ENTRIES["warthog_turret"] = ENTRIES["machinegun_turret_mounted"]
ENTRIES["plasma_turret"] = ENTRIES["plasma_cannon_mounted"]
ENTRIES["missile_turret"] = ENTRIES["missile_pod_mounted"]
# What equipment turns into once it is let go.
GEAR = {"bubble_shield": "bubbleshield", "regenerator": "regenerator", "power_drainer": "powerdrain", "grav_lift": "gravlift",
        "trip_mine": "tripmine", "radar_jammer": "jammer", "deployable_cover": "instantcover", "flare": "superflare"}
ENTRIES.update({f"gear_{i}": (f"objects/equipment/{p}/{p}", "equipment", "") for i, p in GEAR.items()})
ENTRIES["gear_auto_turret"] = ("objects/equipment/autoturret/autoturret", "vehicle", "")
ENTRIES.update({f"equipment_{i}": (f"objects/equipment/{p}_equipment/{p}_equipment", "equipment", "")
                for i, p in EQUIPMENT.items()})
ENTRIES.update(stage.ENTRIES)
#: Models no object tag above points at.
EXTRA_MODELS = {
    "masterchief_fp": CHAR + "masterchief/fp/fp", "masterchief_fp_body": CHAR + "masterchief/fp_body/fp_body",
    "player_spartan_fp": CHAR + "masterchief/mp_masterchief/fp/fp",
    "player_elite_fp": CHAR + "elite/mp_elite/fp/fp", "dervish_fp": CHAR + "dervish/fp/fp", **stage.SHELLS,
}
#: Animation graphs of scenes the game plays that no object uses by itself.
EXTRA_ANIMATIONS = ("objects/giants/scarab/cinematics/perspectives/100pb_scarab_orbital/100pb_scarab_orbital",
                    *stage.ANIMATIONS)
#: Effects made for a cutscene that the game plays too.
EXTRA_EFFECTS = (("effect", "fx/cinematics/100pb_scarab_orbital/scarab_impact"), *stage.EFFECTS)
#: Player models carry every armour later games added to them; the game wears Halo 3's own.
LATER_ARMOUR = ("el_", "belos", "blackguard", "drengr", "raven", "spi", "xbox", "legacy", "vanity", "legendary")
PLAYER_MODELS = (CHAR + "masterchief/mp_masterchief/", CHAR + "elite/mp_elite/")


#: How a shield shimmers when it is hit: whose has no way of its own first.
SHIMMERS = ("globals/global_shield_impact_settings", "globals/elite_3p_shield_impact", "globals/elite_fp_shield_impact",
            "globals/masterchief_fp_shield_impact")

#: Debris of things the game does not have.
NO_DEBRIS = ("/ambient_life/", "/civilian", "/sentinel_constructor/")


def _halo3_armour(permutation: str) -> bool:
    return not permutation.startswith(LATER_ARMOUR)


class Library:
    def __init__(self, kit: H3EKArchive | H3EKFolder, out: Path, force: bool = False,
                 voices: Path | None = None, sfx: Path | None = None, workers: int = 1,
                 step=lambda what, done, whole: None) -> None:
        self.kit, self.out, self.force, self.voices, self.sfx, self.step = kit, out, force, voices, sfx, step
        self.workers = max(1, workers)
        self.shaders = ShaderLibrary(kit.read)
        self.problems: list[str] = []
        self.failed: list[str] = []

    def _wrong(self, what: str, error: Exception) -> None:
        """What the kit does not have is said and left out; anything else is a fault of this converter."""
        (self.problems if isinstance(error, NotInKit) else self.failed).append(f"{what}: {type(error).__name__} {error}")

    def describe(self, entries: dict[str, tuple[str, str, str]]) -> dict[str, Any]:
        seen: dict[tuple[str, str], dict[str, Any]] = {}
        table: dict[str, Any] = {}

        def look(name: str, path: str, kind: str) -> bool:
            if (path, kind) not in seen:
                try:
                    seen[path, kind] = objects.describe(self.kit.read, path, kind)
                except Exception as error:  # noqa: BLE001 - told at the end, the rest still builds
                    self._wrong(f"{name}: {path}.{kind}", error)
                    return False
                # Turrets, shields and backpacks a variant wears come along with it.
                for variant in seen[path, kind].get("variants", ()):
                    for worn in variant.get("objects", ()):
                        look(f"worn by {name}", worn["object"], worn["type"])
            return True

        for name, (path, kind, variant) in entries.items():
            if not look(name, path, kind):
                continue
            if "model" not in seen[path, kind]:
                if kind != "projectile":  # most shots are nothing but their effects
                    self.problems.append(f"{name}: {path}.{kind} shows nothing")
                continue
            names = {v["name"] for v in seen[path, kind]["variants"]}
            if variant and variant not in names:
                self.problems.append(f"{name}: no variant {variant!r} in {sorted(names)}")
            table[name] = {"object": f"{path}.{kind}", "variant": variant or seen[path, kind]["default"]}
        return {"ids": table, "objects": {f"{p}.{k}": o for (p, k), o in seen.items() if "model" in o or "attachments" in o}}

    def bodies(self, shown: dict[str, Any]) -> dict[str, Any]:
        """The physics models of everything that can fall over or break off."""
        out: dict[str, Any] = {}
        for o in shown.values():
            path = o.get("physics")
            if not path or path in out or o["type"] not in ("biped", "crate", "creature", "weapon") or "model" not in o:
                continue
            try:
                out[path] = bodies.describe(TagFile(self.kit.read(f"tags/{path}.physics_model")),
                                            TagFile(self.kit.read(f"tags/{o['model']}.render_model")))
            except Exception as error:  # noqa: BLE001 - told at the end, the rest still builds
                self._wrong(f"body {path}", error)
        return out

    def model(self, path: str) -> set[str]:
        """Writes one model; returns the bitmaps it needs."""
        target = self.out / "models" / f"{path}.hkm"
        if self.force or not target.exists():
            if path == tether.PATH:
                data = tether.build(self.kit, self.shaders)
            elif path in stage.SHELLS.values():
                data = levels.convert(self.kit.read(f"tags/{path}.scenario_structure_bsp"), self._material, path)
            else:
                data = models.convert(self.kit.read(f"tags/{path}.render_model"), self._material,
                                      _halo3_armour if path.startswith(PLAYER_MODELS) else None)
            files.put(target, data)
        header = models.read(target.read_bytes())[0]
        return {m["tex"] for material in header["materials"] if material for m in material["maps"].values()}

    def _material(self, group: str, path: str) -> dict[str, Any] | None:
        try:
            return self.shaders.shader(group, path)
        except KeyError as error:
            self.problems.append(f"material {path}: {error}")
            return None

    def texture(self, path: str) -> None:
        target = self.out / _texture(path)
        if self.force or not target.exists():
            if path.endswith(maps.SHEET) and f"tags/{path}.bitmap" not in self.kit.entries:
                data = waters.sheet(self.kit.read(f"tags/{path.removesuffix(maps.SHEET)}.bitmap"))
            else:
                data = bitmaps.convert(self.kit.read(f"tags/{path}.bitmap"))
            files.put(target, data)

    def _whose(self, table: dict[str, Any]) -> dict[str, set[str]]:
        """In which jars each model is needed: "" for the mod's own."""
        used: dict[str, set[str]] = collections.defaultdict(set)
        for name in (*maps.MAPS, *maps.ROOMS, *maps.LEVELS):
            text = json.loads((self.out / "maps" / f"{name}.json").read_text())
            for what in {text.get("sky", ""), *(s.get("sky", "") for s in text.get("sections", ())), *(f"map:{t['what']}" for t in text["things"])}:
                used[what].add(_pack(name))
        out: dict[str, set[str]] = collections.defaultdict(set)
        for name, row in table["ids"].items():
            model = table["objects"].get(row.get("object", ""), {}).get("model")
            if model:
                out[model] |= used.get(name.split("@")[0], set()) if name.startswith("map:") else {""}
        return {k: v or {""} for k, v in out.items()}

    def photos(self, folder: Path) -> None:
        """What Halo's lists show of maps, places and vehicles. The kit has no such pictures, so they're taken in the game: ``<folder>/<name>.png``."""
        for taken in sorted(folder.glob("*.png")):
            from PIL import Image
            target = self.out / "textures" / "photo" / f"{taken.stem}.h3tx"
            files.put(target, bitmaps.photo(Image.open(taken)))

    def solid(self, path: str) -> None:
        target = self.out / "solids" / f"{path}.json"
        if self.force or not target.exists():
            data = solids.convert(TagFile(self.kit.read(f"tags/{path}.collision_model")).root)
            files.put(target, json.dumps(data, separators=(",", ":")))

    def animation(self, path: str) -> None:
        target = self.out / "animations" / f"{path}.hka"
        if self.force or not target.exists():
            data, problems = animations.convert(self.kit.read(f"tags/{path}.model_animation_graph"))
            self.problems += [f"animation {path} {p}" for p in problems]
            files.put(target, data)

    def hulls(self, stood: dict[str, Any], objects_: dict[str, Any]) -> None:
        """What vehicles, crates and machines are solid as, and where they push whoever comes into them."""
        folder = self.out / "hulls"
        hulls.export_hulls(self.kit, folder)
        vehicles.export_vehicles(self.kit, self.out / "vehicles")
        for path, row in stood.items():
            known = objects_[row["object"]]
            if known["type"] not in ("crate", "device_machine", "scenery") or "physics" not in known:
                continue
            try:
                shape = hulls.HullReader(TagFile(self.kit.read(f"tags/{known['physics']}.physics_model")),
                                         TagFile(self.kit.read(f"tags/{known['model']}.render_model"))).export(f"map:{path}", known["physics"])
            except Exception as error:  # noqa: BLE001 - told at the end, the rest still builds
                self._wrong(f"hull {path}", error)
                continue
            files.put(folder / f"{path}.json", json.dumps(shape, separators=(",", ":")))

    def wreck(self) -> None:
        """What is solid of the ship the story begins in. Its model has to be there."""
        known = objects.describe(self.kit.read, wreck.WHOLE_SHIP, "scenery")
        ship = hulls.HullReader(TagFile(self.kit.read(f"tags/{known['physics']}.physics_model")),
                                TagFile(self.kit.read(f"tags/{known['model']}.render_model"))).export(f"map:{wreck.WHOLE_SHIP}", known["physics"])
        files.put(self.out / "hulls" / f"{wreck.HULL}.json", json.dumps(wreck.body((self.out / "models" / f"{wreck.HULL}.hkm").read_bytes(), ship), separators=(",", ":")))
        for path in deck.STANDS.values():
            target, known = self.out / "hulls" / f"{path}.json", objects.describe(self.kit.read, path, "crate")
            if not target.exists() and "physics" in known:
                shape = hulls.HullReader(TagFile(self.kit.read(f"tags/{known['physics']}.physics_model")),
                                         TagFile(self.kit.read(f"tags/{known['model']}.render_model"))).export(f"film:{path}", known["physics"])
                files.put(target, json.dumps(shape, separators=(",", ":")))

    def deck(self, objects_: dict[str, Any]) -> None:
        """What is down there, and what one carries up from it."""
        for path in (deck.COIL, deck.BOMB, deck.HELD):
            self.model(path)
        deck.write(self.out, objects_)
        deck.cell(self.out, objects_, objects.describe(self.kit.read, deck.BOMB, "weapon"))

    def build(self, budget: float) -> bool:
        """Builds what is missing for at most ``budget`` seconds; True once everything is there."""
        start = time.monotonic()
        self.step("Weapons, vehicles and everybody in them", 0, 0)
        played = effects.Effects(self.kit, self.shaders)
        filmed, heard = films.played(self.kit)
        for kind, path in (*effects.everything(self.kit), *EXTRA_EFFECTS, *deck.PLAYED, *sorted(filmed)):
            played.add(kind, path)
        known = self.out / "camps.json"
        pitched = (json.loads(known.read_text()) if known.exists() and not self.force else camps.build(self.kit)) | camps.nests()
        stood = maps.entries(self.kit) | camps.entries(pitched)
        arms, armoury = armory.build(self.kit, {**ENTRIES, **{i: e for i, e in stood.items() if e[1] in ("crate", "device_machine")}},
                                     played.acting())
        self.problems += armoury.problems
        shots = {f"shot:{path}": (path, "projectile", "") for path in arms["rounds"]}
        loose = {f"loose:{path}": (path, "crate", "") for kind, path in played.objects
                 if kind == "bloc" and not any(n in path for n in NO_DEBRIS)}
        table = self.describe({**ENTRIES, **stood, **shots, **loose, **films.entries(self.kit), **deck.entries()})
        for o in list(table["objects"].values()):
            for kind, path, *_ in o.get("attachments", ()):
                if kind in effects.WRITTEN:
                    played.add(kind, path)
        for name, path in EXTRA_MODELS.items():
            table["ids"][name] = {"model": path}
        table["ids"]["tether"], table["objects"][f"{tether.PATH}.scenery"] = tether.entry()
        self.out.mkdir(parents=True, exist_ok=True)
        files.put(known, json.dumps(pitched, separators=(",", ":")))
        files.put(self.out / "arms.json", json.dumps(arms, separators=(",", ":")))
        before = self.out / "objects.json"
        if before.exists():
            gone = json.loads(before.read_text())["objects"].keys() - table["objects"].keys()
            self.failed += [f"{o} was there the last time" for o in sorted(gone)]
        files.put(before, json.dumps(table, separators=(",", ":")))
        files.put(self.out / "bodies.json", json.dumps(self.bodies(table["objects"]), separators=(",", ":")))
        thoughts, spoken, wrong = minds.build(self.kit)
        files.put(self.out / "minds.json", json.dumps(thoughts, separators=(",", ":")))
        self.problems += wrong
        aboard, wrong = crews.build(self.kit, {o["object"].rsplit(".", 1)[0]: i for i, o in table["ids"].items()
                                               if o.get("object", "").endswith(".weapon") and not i.startswith("map:")})
        files.put(self.out / "crews.json", json.dumps(aboard, separators=(",", ":")))
        self.problems += wrong
        for path in sorted(armoury.solids):
            self.solid(path)
        wanted = {o["model"] for o in table["objects"].values() if "model" in o} | set(EXTRA_MODELS.values())
        wanted |= {p for o in table["objects"].values() for p in o.get("first_person", {}).values()}
        moves = {o["animation"] for o in table["objects"].values() if "animation" in o and "/cinematics/" not in o["animation"]}
        moves |= {p for o in table["objects"].values() for p in o.get("first_person_animation", {}).values()}
        moves |= set(EXTRA_ANIMATIONS) | films.graphs(self.kit)
        todo_anim = [p for p in sorted(moves) if self.force or not (self.out / "animations" / f"{p}.hka").exists()]
        if self.workers > 1 and len(todo_anim) >= 8:
            self.kit.take([f"tags/{p}.model_animation_graph" for p in todo_anim], hands=self.workers)
            with ProcessPoolExecutor(max_workers=self.workers, initializer=_worker_init,
                                     initargs=(self.kit.path, self.kit.cache, self.out)) as pool:
                for n, (path, probs, err) in enumerate(pool.map(_worker_animation, todo_anim)):
                    self.step("Animations", n, len(todo_anim))
                    self.problems += probs
                    if err:
                        self._wrong(f"animation {path}", err)
        else:
            for n, path in enumerate(sorted(moves)):
                if time.monotonic() - start > budget:
                    return False
                self.step("Animations", n, len(moves))
                try:
                    self.animation(path)
                except Exception as error:  # noqa: BLE001 - told at the end, the rest still builds
                    self._wrong(f"animation {path}", error)
        effects.write(played, self.out)
        self.problems += played.problems
        noise = sounds.Sounds(self.kit, self.out, self.force, self.voices, self.sfx, self.step)
        for kind, path in played.sounds:
            noise.want(kind, path)
        for path in sorted(moves):
            for heard in animations.read((self.out / "animations" / f"{path}.hka").read_bytes())[0].get("sounds", ()):
                noise.want("sound", heard.rsplit(".", 1)[0] if heard.endswith(".sound") else heard)
        for o in table["objects"].values():
            for kind, path, *_ in o.get("attachments", ()):
                if kind not in ("cloth", "antenna"):
                    noise.want(kind, path)
            for key in ("opens", "shuts"):
                if key in o.get("device", {}):
                    noise.want("sound", o["device"][key])
        screen = hud.Hud(self.kit)
        hud.write(screen, screen.build(), self.out)
        self.problems += screen.problems
        for kind, path in screen.sounds:
            noise.want(kind, path)
        for kind, path in (*stage.SOUNDS, *sounds.music(self.kit), *air.write(self.kit, self.out)):
            noise.want(kind, path)
        for name, (_, level, *_) in (maps.MAPS | maps.ROOMS | maps.LEVELS).items():
            own = maps.belongs(name)
            for path, *at in air.noises(self.kit, TagFile(self.kit.read(f"tags/{level}.scenario")).root, np.zeros(3)):
                if own(at[:3]):
                    noise.want("sound_looping", path)
        for level_name, (_, level, _) in maps.LEVELS.items():
            cached_mission = self.out / "maps" / level_name / "mission.json"
            mission_data = (json.loads(cached_mission.read_text()) if cached_mission.exists() and not self.force
                            else missions.write(self.kit, TagFile(self.kit.read(f"tags/{level}.scenario")).root, np.zeros(3)))
            for kind, path in missions.sounds(mission_data):
                if path.startswith("sound/dialog/"):
                    spoken.add(path)
                else:
                    noise.want(kind, path)
        for kind, path in heard:
            if path.startswith("sound/dialog/"):
                spoken.add(path)
            else:
                noise.want(kind, path)
        noise.want("sound", "sound/weapons/battle_rifle/flashlight")
        for path in sounds.announcer(self.kit):  # his words are in the kit's own bank, unlike everybody else's
            noise.want("sound", path)
        rules = matches.describe(self.kit)
        files.put(self.out / "match.json", json.dumps(rules, separators=(",", ":")))
        for path in sorted(matches.sounds(rules)):
            noise.want("sound", path)
        noise.speech(spoken)
        noise.write()
        self.problems += noise.problems
        files.put(self.out / "menu.json", json.dumps(stage.export_menu(self.kit), separators=(",", ":")))
        above = sky.export_sky(self.kit)
        files.put(self.out / "sky.json", json.dumps(above, separators=(",", ":")))
        boards, shown = screens.export_screens(self.kit)
        files.put(self.out / "screens.json", json.dumps(boards, separators=(",", ":")))
        widgets, hung = dangles.build(self.kit, table["objects"], self._material)
        files.put(self.out / "widgets.json", json.dumps(widgets, separators=(",", ":")))
        textures = {t for t in played.bitmaps | screen.bitmaps | shown | hung | set(above["pictures"].values()) if f"tags/{t}.bitmap" in self.kit.entries}
        shimmers = {p: armory.plain(TagFile(self.kit.read(f"tags/{p}.shield_impact")).root) for p in SHIMMERS}
        files.put(self.out / "shimmers.json", json.dumps(shimmers, separators=(",", ":")))
        textures |= {row[f"shield_impact_noise_texture_{i}"].rsplit(".", 1)[0] for row in shimmers.values() for i in (1, 2)}
        textures |= maps.building(self.kit, self.out, self._material)
        needs: dict[str, set[str]] = collections.defaultdict(set)
        todo_maps = [name for name in (*maps.MAPS, *maps.ROOMS)
                     if self.force or not all((self.out / "maps" / f"{name}.{end}").exists() for end in ("look", "ground", "light", "green", "json"))]
        if self.workers > 1 and len(todo_maps) > 1:
            with ProcessPoolExecutor(max_workers=min(self.workers, len(todo_maps)), initializer=_worker_init,
                                     initargs=(self.kit.path, self.kit.cache, self.out)) as pool:
                for n, probs in enumerate(pool.map(_worker_map, todo_maps)):
                    self.step("Multiplayer maps", n + 1, len(todo_maps))
                    self.problems += probs
        else:
            for n, name in enumerate(todo_maps):
                if time.monotonic() - start > budget:
                    return False
                self.step("Multiplayer maps", n, len(todo_maps))
                maps.export(self.kit, self.out, name, self._material, shaders=self.shaders)
        for name in (*maps.MAPS, *maps.ROOMS):
            needs[_pack(name)] |= maps.pictures(self.out, name)
        self.films()
        for name in maps.LEVELS:
            if self.force or journeys.pictures(self.out, name) is None:
                journeys.export(self.kit, self.out, name, self._material, self.shaders,
                                self.kit.cache.parent / "levels" / name, workers=self.workers, step=self.step)
            needs[_pack(name)] |= journeys.pictures(self.out, name)
        self.hulls({i[4:]: o for i, o in table["ids"].items() if i.startswith("map:")}, table["objects"])
        whose = self._whose(table)
        todo_models = [p for p in sorted(wanted) if self.force or not (self.out / "models" / f"{p}.hkm").exists()]
        if self.workers > 1 and len(todo_models) >= 16:
            with ProcessPoolExecutor(max_workers=self.workers, initializer=_worker_init,
                                     initargs=(self.kit.path, self.kit.cache, self.out)) as pool:
                for n, (path, probs, err) in enumerate(pool.map(_worker_model, todo_models)):
                    self.step("Models", n, len(todo_models))
                    self.problems += probs
                    if err:
                        self._wrong(f"model {path}", err)
        for path in sorted(wanted):
            if time.monotonic() - start > budget:
                return False
            try:
                for pack in whose.get(path, {""}):
                    needs[pack] |= self.model(path)
            except Exception as error:  # noqa: BLE001 - told at the end, the rest still builds
                self._wrong(f"model {path}", error)
        torn: dict[str, Any] = {"ids": {}, "objects": {}}
        wreck.write(self.out, torn)
        self.deck(torn)
        self.wreck()
        files.put(self.out / "films" / "objects.json", json.dumps(torn, separators=(",", ":")))
        self.photos(PHOTOS)
        needs[""] |= textures
        files.put(self.out / "packs.json", json.dumps(_packs(self.out, needs), separators=(",", ":")))
        textures = set().union(*needs.values())
        todo_tex = [p for p in sorted(textures) if self.force or not (self.out / _texture(p)).exists()]
        if self.workers > 1 and len(todo_tex) >= 32:
            self.kit.take([f"tags/{p.removesuffix(maps.SHEET) if p.endswith(maps.SHEET) and f'tags/{p}.bitmap' not in self.kit.entries else p}.bitmap"
                           for p in todo_tex], hands=self.workers)
            with ProcessPoolExecutor(max_workers=self.workers, initializer=_worker_init,
                                     initargs=(self.kit.path, self.kit.cache, self.out)) as pool:
                for n, (path, err) in enumerate(pool.map(_worker_texture, todo_tex)):
                    self.step("Pictures", n, len(todo_tex))
                    if err:
                        self._wrong(f"texture {path}", err)
        else:
            for n, path in enumerate(todo_tex):
                if time.monotonic() - start > budget:
                    return False
                self.step("Pictures", n, len(todo_tex))
                try:
                    self.texture(path)
                except Exception as error:  # noqa: BLE001 - told at the end, the rest still builds
                    self._wrong(f"texture {path}", error)
        return True


    def films(self) -> None:
        for name, (_, room) in films.FILMS.items():
            films.export(self.kit, self.out, name, json.loads((self.out / "maps" / f"{room}.json").read_text())["shift"])
        for name in films.BORROWED:
            films.export(self.kit, self.out, name, (0.0, 0.0, 0.0))

    def only_films(self) -> bool:
        """Writes what Halo's cutscenes need on top of files that were made before there were any: a small pack of its own, or beside those."""
        played, (filmed, heard) = effects.Effects(self.kit, self.shaders), films.played(self.kit)
        rooms = {room for _, room in films.FILMS.values()} | {deck.ROOM}
        more = self.describe(films.entries(self.kit) | maps.entries(self.kit, rooms) | deck.entries())
        for kind, path in {*filmed, *deck.PLAYED, *((a[0], a[1]) for o in more["objects"].values() for a in o.get("attachments", ()) if a[0] in effects.WRITTEN)}:
            played.add(kind, path)
        effects.write(played, self.out)
        for path in sorted(films.graphs(self.kit) | {o["animation"] for o in more["objects"].values() if "animation" in o}):
            self.animation(path)
        textures = {t for t in played.bitmaps if f"tags/{t}.bitmap" in self.kit.entries}
        for path in sorted({o["model"] for o in more["objects"].values() if "model" in o}):
            textures |= self.model(path)
        for room in sorted(rooms):
            if self.force or not (self.out / "maps" / f"{room}.json").exists():
                maps.export(self.kit, self.out, room, self._material, shaders=self.shaders)
            textures |= maps.pictures(self.out, room)
        self.films()
        wreck.write(self.out, more)
        self.deck(more)
        self.wreck()
        for n, path in enumerate(sorted(textures)):
            self.step("Pictures", n, len(textures))
            self.texture(path)
        noise = sounds.Sounds(self.kit, self.out, self.force, self.voices, self.sfx, self.step)
        noise.wanted, noise.loops = set(), set()  # everything else has been made
        for kind, path in (*played.sounds, *(h for h in heard if not h[1].startswith("sound/dialog/"))):
            noise.want(kind, path)
        noise.speech({path for _, path in heard if path.startswith("sound/dialog/")})
        noise.write()
        noise.leave()
        self.problems += played.problems + noise.problems
        files.put(self.out / "films" / "objects.json", json.dumps(more, separators=(",", ":")))
        return True


def _pack(name: str) -> str:
    """The jar a map goes into."""
    return "" if name in HOME else name if name in maps.LEVELS else "maps"


def _texture(path: str) -> str:
    return f"textures/{path.replace(' ', '_')}.h3tx"


def _packs(library: Path, needs: dict[str, set[str]]) -> dict[str, dict[str, list[str]]]:
    """What goes into each jar beside the mod: its maps, what is said in them, and the pictures nobody else needs."""
    count = collections.Counter(p for some in needs.values() for p in some)
    out = {}
    for name in (*maps.MAPS, *maps.LEVELS):
        if _pack(name):
            out.setdefault(_pack(name), {"maps": [], "files": []})["maps"].append(name)
    for pack, row in out.items():
        row["files"] = sorted(_texture(p) for p in needs[pack] if count[p] == 1)
        if pack in maps.LEVELS:
            lines = json.loads((library / "maps" / pack / "mission.json").read_text())["lines"].values()
            row["files"] += sorted({f"sounds/{sounds.kept(say[1])}.hks" for line in lines for say in line["says"]})
    return out


_W_KIT: H3EKArchive | H3EKFolder | None = None
_W_SHADERS: ShaderLibrary | None = None
_W_OUT: Path | None = None


def _worker_init(kit_path: Path, cache: Path, out: Path) -> None:
    global _W_KIT, _W_SHADERS, _W_OUT
    _W_KIT = open_kit(kit_path, cache)
    _W_SHADERS = ShaderLibrary(_W_KIT.read)
    _W_OUT = out


def _worker_animation(path: str) -> tuple[str, list[str], Exception | None]:
    try:
        data, problems = animations.convert(_W_KIT.read(f"tags/{path}.model_animation_graph"))
        target = _W_OUT / "animations" / f"{path}.hka"
        files.put(target, data)
        return path, [f"animation {path} {p}" for p in problems], None
    except Exception as error:  # noqa: BLE001
        return path, [], error


def _worker_model(path: str) -> tuple[str, list[str], Exception | None]:
    probs: list[str] = []

    def mat(group: str, mpath: str):
        try:
            return _W_SHADERS.shader(group, mpath)
        except KeyError as err:
            probs.append(f"material {mpath}: {err}")
            return None

    try:
        if path == tether.PATH:
            data = tether.build(_W_KIT, _W_SHADERS)
        elif path in stage.SHELLS.values():
            data = levels.convert(_W_KIT.read(f"tags/{path}.scenario_structure_bsp"), mat, path)
        else:
            data = models.convert(_W_KIT.read(f"tags/{path}.render_model"), mat,
                                  _halo3_armour if path.startswith(PLAYER_MODELS) else None)
        target = _W_OUT / "models" / f"{path}.hkm"
        files.put(target, data)
        return path, probs, None
    except Exception as error:  # noqa: BLE001
        return path, probs, error


def _worker_texture(path: str) -> tuple[str, Exception | None]:
    try:
        if path.endswith(maps.SHEET) and f"tags/{path}.bitmap" not in _W_KIT.entries:
            data = waters.sheet(_W_KIT.read(f"tags/{path.removesuffix(maps.SHEET)}.bitmap"))
        else:
            data = bitmaps.convert(_W_KIT.read(f"tags/{path}.bitmap"))
        target = _W_OUT / _texture(path)
        files.put(target, data)
        return path, None
    except Exception as error:  # noqa: BLE001
        return path, error


def _worker_map(name: str) -> list[str]:
    probs: list[str] = []

    def mat(group: str, mpath: str):
        try:
            return _W_SHADERS.shader(group, mpath)
        except KeyError as err:
            probs.append(f"material {mpath}: {err}")
            return None

    maps.export(_W_KIT, _W_OUT, name, mat, shaders=_W_SHADERS)
    return probs


def _filter_heavy(lines: list[str], selected_maps: set[str], selected_levels: set[str], have_external_sfx: bool) -> list[str]:
    """Skip extracting heavy BSP/lightmap/sfx files that belong to unselected maps or levels."""
    all_mp_dirs = {v[1].rsplit("/", 1)[0] + "/" for v in maps.MAPS.values()}
    keep_mp_dirs = {maps.MAPS[n][1].rsplit("/", 1)[0] + "/" for n in selected_maps if n in maps.MAPS}
    all_sp_dirs = {v[1].rsplit("/", 1)[0] + "/" for v in maps.LEVELS.values()}
    keep_sp_dirs = {maps.LEVELS[n][1].rsplit("/", 1)[0] + "/" for n in selected_levels if n in maps.LEVELS}
    out = []
    for line in lines:
        line = line.strip()
        if not line:
            continue
        if have_external_sfx and line in ("fmod/pc/sfx.fsb", "fmod/pc/sfx.fsb.info"):
            continue
        rel = line.removeprefix("tags/")
        if any(rel.startswith(d) for d in all_mp_dirs) and not any(rel.startswith(d) for d in keep_mp_dirs):
            continue
        if any(rel.startswith(d) for d in all_sp_dirs) and not any(rel.startswith(d) for d in keep_sp_dirs):
            continue
        out.append(line)
    return out


def _chosen(asked: str | None, known: dict[str, Any], sets: dict[str, set[str]]) -> set[str]:
    raw = (asked or "all").strip().lower()
    return {"none": set(), "all": set(known), **sets}.get(raw, {n.strip() for n in raw.split(",") if n.strip()})


def wanted(kit: H3EKArchive | H3EKFolder, some_maps: set[str], some_levels: set[str], have_external_sfx: bool) -> list[str]:
    """What has to be taken out of the kit for these maps and levels. Has to be asked before any map is left out of :data:`maps.MAPS`."""
    small = [n for n in kit.entries if n.startswith("tags/") and n.rsplit(".", 1)[-1] not in HEAVY_KINDS]
    heavy = _filter_heavy(HEAVY.read_text(encoding="utf-8").splitlines(), some_maps, some_levels, have_external_sfx)
    return small + ([] if have_external_sfx else ["fmod/pc/sfx.fsb.info"]) + heavy


def main(argv: list[str] | None = None, say=print, step=lambda what, done, whole: None) -> int:
    """``say`` is told what is worth reading, ``step`` how far it is: what is being made, how many of them are, of how many."""
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--kit", type=Path, required=True, help="H3EK.7z or already-extracted H3EK folder")
    parser.add_argument("--cache", type=Path, default=Path("data/h3ek/files"))
    parser.add_argument("--out", type=Path,
                        default=Path("fabric/run/resourcepacks/Halo3-Converted/assets/halo3mc/halo"))
    parser.add_argument("--voices", type=Path, help="the game's own halo3/fmod/pc/<language>.fsb; the kit has no voices")
    parser.add_argument("--sfx", type=Path, help="optional direct halo3/fmod/pc/sfx.fsb from MCC (skips unpacking 724 MB from H3EK.7z)")
    parser.add_argument("--maps", help="multiplayer maps (comma-separated, 'core', 'none', or 'all'; all by default)")
    parser.add_argument("--levels", help="which of the campaign's levels, with commas, such as the_covenant,halo; or none; all by default")
    parser.add_argument("--workers", type=int, default=min(8, os.cpu_count() or 1), help="parallel worker count (default up to 8)")
    parser.add_argument("--force", action="store_true")
    parser.add_argument("--films", action="store_true", help="only what Halo's cutscenes need, for files that were made without them")
    parser.add_argument("--seconds", type=float, default=1e9, help="stop after this long; run again to continue")
    options = parser.parse_args(argv)
    keep_maps = _chosen(options.maps, maps.MAPS, {"core": set(HOME) & set(maps.MAPS)})
    keep_levels = _chosen(options.levels, maps.LEVELS, {})
    sfx = options.sfx
    if sfx is None and options.voices is not None:
        sibling = options.voices.with_name("sfx.fsb")
        if sibling.is_file() and sibling.with_name("sfx.fsb.info").is_file():
            sfx = sibling
    kit = open_kit(options.kit, options.cache)
    needed = wanted(kit, keep_maps, keep_levels, sfx is not None)
    for table, keep in ((maps.MAPS, keep_maps), (maps.LEVELS, keep_levels)):
        for name in table.keys() - keep:
            del table[name]
    library = Library(kit, options.out, options.force, options.voices, sfx=sfx, workers=options.workers, step=step)
    if options.films:
        done = library.only_films()
    else:
        taken = kit.take(needed, hands=options.workers, step=step)
        say(f"{taken} files taken out of the kit")
        done = library.build(options.seconds)
    for problem in library.problems:
        say(f"! {problem}")
    for fault in library.failed:
        say(f"FAILED {fault}")
    say("more to do" if not done else f"{len(library.failed)} things failed" if library.failed else "complete")
    return 2 if not done else 3 if library.failed else 0


if __name__ == "__main__":
    sys.exit(main())
