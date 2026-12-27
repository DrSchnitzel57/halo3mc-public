"""Halo 3's main menu as the mission it is: what stands where, how the camera flies, who moves meanwhile.

``menu.json``::

    {"levels": [id], "sky": id,
     "things": [{"id", "name", "at": [x, y, z], "turn": [x, y, z, w], "size", "moves": {...}, "holds": {marker: id}}],
     "views": {name: {"at", "turn"}},
     "flights": [{"camera": [graph, motion], "moves": {name: [graph, motion]}, "rate", "seconds"}],
     "rooms": {name: {"views": [...], "shows": prefix}}, "air": {...}}

Places are in the game's axes and blocks; ``id`` is one of ``objects.json``. Which motion belongs to whom is
what the menu's own script says (``levels/ui/mainmenu/scripts``).
"""
from __future__ import annotations

import math
from typing import Any

import numpy as np

from converter.h3ek import levels, models, space
from converter.h3ek.effects import Effects
from converter.h3ek.tagfile import TagFile

LEVEL = "levels/ui/mainmenu/"
OWN = LEVEL + "objects/"
#: game id -> (kit object, tag type, variant), for ``library.ENTRIES``
ENTRIES = {
    "menu_sky": (LEVEL + "sky/menu_sky", "scenery", ""),
    "menu_ark": (OWN + "ark_cheap/ark_cheap", "scenery", ""),
    "menu_storm": ("objects/skies/storm/storm_main_menu", "device_machine", ""),
    "menu_clouds": ("objects/skies/clouds_ark/clouds_ark", "scenery", ""),
    "menu_cruiser": ("objects/vehicles/cov_cruiser/cov_cruiser_digging", "scenery", ""),
    "menu_cruiser_far": (OWN + "cov_cruiser_cheap/cov_cruiser_cheap", "scenery", ""),
    "menu_earth": (OWN + "matchmaking_earth/matchmaking_earth", "scenery", ""),
    "menu_warthog": (OWN + "warthog_cheap/warthog_cheap", "scenery", ""),
    "menu_monitor": (OWN + "monitor_cheap/monitor_cheap", "scenery", ""),
    "menu_ship": (OWN + "forerunner_ship_cheap/forerunner_ship", "scenery", ""),
    "menu_banshee": (OWN + "banshee_cheap/banshee_cheap", "scenery", ""),
    "menu_spartan": (OWN + "spartan_cheap/spartan_cheap", "biped", "default"),
    "menu_elite": (OWN + "elite_cheap/elite_cheap", "biped", "default"),
}
#: Level shells, shown as models.
SHELLS = {"menu_ground": LEVEL + "bsp_menu", "menu_lobbies": LEVEL + "bsp_lobbies"}
_BANSHEE = "objects/vehicles/banshee/cinematics/ui/mainmenu/mainmenu"
_CAMERA = "objects/characters/cinematic_camera/ui/main_menu/main_menu"
_CRUISER = "objects/vehicles/cov_cruiser/cinematics/vignettes/030vb_excavation/030vb_excavation"
_CHIEF, _ELITE = "objects/characters/masterchief/masterchief", "objects/characters/elite/elite"
_MONITOR = OWN + "monitor_cheap/monitor_cheap"
_STORM = "objects/skies/storm/storm"
ANIMATIONS = (_BANSHEE, _CAMERA, _CRUISER, _MONITOR, _STORM)

#: What the scene plays that hangs on nothing.
EFFECTS = (("effect", LEVEL + "fx/ground_dust/ground_dust"),)
SOUNDS = (("sound_looping", "sound/game_sfx/ui/main_menu_music/main_menu_music"),
          ("sound_looping", "sound/levels/riverworld/main_menu/the_world/the_world"))

#: Kit object -> our name for it.
_IDS = {path: name for name, (path, _kind, _variant) in ENTRIES.items()} | {
    "objects/characters/masterchief/mp_masterchief/mp_masterchief": "player_spartan",
    "objects/characters/dervish/dervish": "dervish", "objects/weapons/rifle/assault_rifle/assault_rifle": "assault_rifle",
    "objects/weapons/rifle/plasma_rifle/plasma_rifle": "plasma_rifle", "objects/weapons/multiplayer/flag/flag": "flag",
    OWN + "matte_appearance/matte_appearance": "",
}
#: Name in the scenario -> graph, motion, share of full rate, first frame.
_MOVES = {
    "storm": (_STORM, "device:position", 40 / (800 * 30), 0),
    "campaign_chief": (_CHIEF, "ui:rifle:idle:var2", 1.0, 0), "campaign_aribter": (_ELITE, "ui:pistol:idle:var1", 1.0, 0),
    "custom_chief_01": (_CHIEF, "ui:rifle:idle:var3", 1.0, 0), "custom_elite_01": (_ELITE, "ui:dual:idle:var1", 1.0, 0),
    "editor_monitor": (_MONITOR, "ui:idle:var1", 1.0, 0),
    "cruiser1": (_CRUISER, "cinematic_cov_cruiser", 0.009, 0), "cruiser2": (_CRUISER, "cinematic_cov_cruiser1", 0.01, 37),
}
_HOLDS = {
    "campaign_chief": {"right_hand": "assault_rifle"}, "campaign_aribter": {"right_hand_elite": "plasma_rifle"},
    "custom_chief_01": {"right_hand": "assault_rifle"},
    "custom_elite_01": {"right_hand_elite": "plasma_rifle", "left_hand_elite": "plasma_rifle"},
}
_ROOMS = {
    "campaign": ("campaign", ("campaign_in", "campaign", "campaign_path_02", "campaign_path_03", "campaign_path_04"), "campaign_"),
    "matchmaking": ("matchmaking", ("matchmaking_in", "matchmaking", "mm_path_02", "mm_path_03", "mm_path_04"), ""),
    "custom": ("custom games", ("custom_in", "custom_games", "custom_path_02", "custom_path_03", "custom_path_04"), "custom_"),
    "editor": ("editor", ("editor_in", "editor", "editor_path_02", "editor_path_03", "editor_path_04"), "editor_"),
    "theater": ("theater", ("theater_in", "theater", "theater_path_02", "theater_path_03", "theater_path_04"), "cruiser3"),
}


def _place(position, rotation) -> dict[str, Any]:
    return {"at": models._point(position), "turn": levels.quaternion(levels.turn(*(float(v) for v in rotation)))}


def _view(position, angles) -> dict[str, Any]:
    """Where a camera stands. Its angles come as yaw, roll and how far it looks down."""
    yaw, roll, down = (float(v) for v in angles)
    return _place(position, (yaw, -down, roll))


def sky_light(kit, sky: str) -> dict[str, Any]:
    """The light a sky was baked to give: its sun, and what falls on a surface from the rest of it by the way that faces."""
    rows = TagFile(kit.read(f"tags/{sky}.render_model")).root["sky lights"]
    if not len(rows):
        return {}
    way = np.array([r["direction"] for r in rows], float)
    power = np.array([r["intensity"] for r in rows], float) * np.array([r["solid angle"] for r in rows], float)[:, None]
    sun = int(power.sum(1).argmax())
    rest = np.delete(np.arange(len(rows)), sun)

    def falls(normal) -> np.ndarray:
        return (power[rest] * np.maximum(way[rest] @ np.array(normal, float), 0)[:, None]).sum(0) / math.pi

    def text(v) -> list[float]:
        return [round(float(c), 5) for c in v]

    around = np.mean([falls((math.cos(a), math.sin(a), 0)) for a in np.arange(8) * math.pi / 4], 0)
    return {"towards": text(space.vectors(way[sun])[0]), "sun": text(power[sun] / math.pi), "above": text(falls((0, 0, 1))),
            "around": text(around), "below": text(falls((0, 0, -1)))}


def export_menu(kit) -> dict[str, Any]:
    root = TagFile(kit.read(f"tags/{LEVEL}mainmenu.scenario")).root
    names = [n["name"] for n in root["object names"]]
    things = []
    for block, palette in (("scenery", "scenery palette"), ("bipeds", "biped palette"), ("machines", "machine palette"),
                           ("weapons", "weapon palette")):
        for one in root[block]:
            body = one["object data"]
            name = names[one["name"]] if one["name"] >= 0 else ""
            path = root[palette][one["type"]]["name"].path
            known = _IDS.get(path, "")
            # Guns lie about under the ground until the script hands them out.
            if not known or block == "weapons" and known != "flag" or name in ("chief", "elite"):
                continue
            thing = {"id": known, "name": name, **_place(body["position"], body["rotation"])}
            if body["scale"]:
                thing["size"] = round(float(body["scale"]), 4)
            if name in _MOVES:
                graph, motion, rate, first = _MOVES[name]
                thing["moves"] = {"graph": graph, "motion": motion, "rate": rate, "first": first}
            if name in _HOLDS:
                thing["holds"] = _HOLDS[name]
            things.append(thing)
    dust = [_place(one["object data"]["position"], one["object data"]["rotation"]) for one in root["effect scenery"]]
    views = {p["name"]: _view(p["position"], p["orientation"]) for p in root["cutscene camera points"]}
    flights = [{"camera": [_CAMERA, f"camera_path_main{i + 1}"], "rate": 0.5, "seconds": 1599 / 30,
                "moves": {f"banshee{b + 1}": [_BANSHEE, f"cin_banshee{i * 2 + b + 1}"] for b in range(2)}} for i in range(3)]
    air = {}
    for row in TagFile(kit.read(f"tags/{LEVEL}sky/menu.sky_atm_parameters")).root["atmosphere settings"]:
        air = {"colour": [round(float(v), 5) for v in row["Color"]], "intensity": row["Intensity"], "sea": row["Sea Level"],
               "pitch": row["Pitch [0 to 90]"], "heading": row["Heading [0 to 360]"], "rayleigh_height": row["Rayleign Height Scale"],
               "mie_height": row["Mie Height Scale"], "rayleigh": row["Rayleigh Multiplier"], "mie": row["Mie Multiplier"],
               "phase": row["Sun Phase Function"], "desaturation": row["De-saturation"], "thickest": row["Max Fog Thickness"]}
        break
    # How the level's own screen effect and camera colour the finished picture.
    look = Effects(kit)._area_screen_effect(TagFile(kit.read(f"tags/{LEVEL}sky/ui.area_screen_effect")).root)["screens"][0]
    camera = TagFile(kit.read(f"tags/{LEVEL}sky/menu.camera_fx_settings")).root
    glow = [round(float(camera[f"bloom_{k}"][n]), 4) for k, n in
            (("point", "bloom point"), ("inherent", "inherent bloom"), ("intensity", "bloom intensity"))]
    return {"look": look, "glow": glow, "levels": list(SHELLS), "sky": "menu_sky", "things": things, "views": views, "flights": flights, "dust": dust,
            "light": sky_light(kit, LEVEL + "sky/sky"),
            "rooms": {k: {"says": s, "views": list(v), "shows": p} for k, (s, v, p) in _ROOMS.items()}, "air": air}
