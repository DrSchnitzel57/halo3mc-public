"""Halo 3's own cutscenes: who is in them, how they move, and where the camera is in every picture.

``films/<name>.json``::

    {"room": the map it plays in, "scenes": [{"name", "at": [x, y, z], "turn": [x, y, z, w],
      "actors": [{"name", "id", "graph", "motion", "shots": bits}],
      "shots": [{"frames", "first": number of its first picture, "light": [...], "lines": [[frame, sound, who, his words, his mouth]], "sounds": [[frame, sound]],
                 "effects": [{"at": frame, "effect", "on": actor, "marker"}], "values": [{"on", "name", "keys": [[frame, value, over]]}],
                 "fades": [[frame, black or not, over]]}]}]}

``films/<name>.eye`` has 8 floats for every picture, 30 a second: where the camera is, its turn (it looks along -z) and how wide it sees from
top to bottom, in radians. Places count from ``at`` and ``turn`` of the scene, which are in the room; all are in the game's axes and blocks.
His mouth is what ``lips.curves`` has. An actor's motion in a shot is called ``<motion>_<number of the shot>`` in his graph, and has him where he belongs without another place.
"""
from __future__ import annotations

import json
import math
import os
import re
from pathlib import Path
from typing import Any

import numpy as np

from converter.h3ek import files, levels, lips, matches, space
from converter.h3ek.tagfile import TagFile

#: Name -> Halo's cinematic, and the room of ``maps.ROOMS`` it plays in.
FILMS = {"epilogue": ("cinematics/ubercam_exports/130lc_epilogue/130lc_epilogue", "dawn")}
#: Where what is said in them is written down, and who speaks, by the last letters of a line's name.
WORDS = {"epilogue": "130_epilogue"}
SPEAKERS = {"cor": "cortana", "mas": "chief"}
#: Halo's other cutscenes, out of which ours take motions and cameras. They are written down without a room, and nobody can watch them.
BORROWED = {"base": "020la_secret_base", "shadow": "050lb_shadow_of_intent", "found": "070lb_343_found", "reveal": "070lc_waypoint_reveal", "pickup": "070ld_pelican_pickup",
            "citadel": "100la_citadel_arrival", "captive": "100lc_miranda", "truth": "100ld_confront_truth", "johnson": "120lb_johnson", "core": "120lc_activation",
            "escape": "130la_escape", "earth": "130lb_earth"}
#: Who and what ours have in them that none of :data:`FILMS` has: path, kind, variant.
ALSO: tuple[tuple[str, str, str], ...] = (("objects/characters/marine/marine_female/marine_female", "biped", ""),
                                          ("objects/cinematics/forerunner/index_holo_human/index_holo_human", "scenery", ""))
#: Our own scenes as the mod has them: whatever graph somebody in them moves by is taken along. More of them, for trying out, in ``HALO3MC_MOVES``.
OURS = Path(__file__).parents[2] / "fabric" / "src" / "main" / "resources" / "halo3mc" / "films"
MOVES: tuple[str, ...] = tuple(sorted({g for f in OURS.glob("*.json") for g in re.findall(r'"graph": ?"([^"]*/cinematics/[^"]+)"', f.read_text(encoding="utf-8"))}
                                      | {g for g in os.environ.get("HALO3MC_MOVES", "").split(",") if g}))
#: For whoever works on a new one: the names of those that are taken along with everybody in them, so that they can be watched.
BENCH = tuple(n for n in os.environ.get("HALO3MC_BENCH", "").split(",") if n)
KINDS = {"bipd": "biped", "weap": "weapon", "scen": "scenery", "bloc": "crate", "mach": "device_machine", "vehi": "vehicle", "eqip": "equipment"}
#: Pictures a second, and how much wider than high Halo's are.
RATE, WIDE = 30, 16 / 9
FADE = re.compile(r"\((?:cinematic_)?fade_(in|out) (?:[\d.]+ ){3}([\d.]+)\)")


def _root(kit, path: str):
    return TagFile(kit.read(f"tags/{path}")).root


def _film(name: str) -> str:
    return FILMS[name][0] if name in FILMS else f"cinematics/ubercam_exports/{BORROWED[name]}/{BORROWED[name]}"


def _scenes(kit, name: str):
    return [_root(kit, f"{s['scene'].path}.cinematic_scene") for s in _root(kit, f"{_film(name)}.cinematic")["scenes"]]


def _id(actor) -> str:
    variant = actor["variant name"]
    return f"film:{actor['object type'].path}" + (f"@{variant}" if variant else "")


def _actors(kit):
    for name in (*FILMS, *BENCH):
        for scene in _scenes(kit, name):
            yield from (a for a in scene["objects"] if a["object type"])


def entries(kit) -> dict[str, tuple[str, str, str]]:
    """Everybody and everything in them, for ``library.describe``."""
    return {_id(a): (a["object type"].path, KINDS[a["object type"].group.strip()], a["variant name"]) for a in _actors(kit)} | {
        f"film:{path}" + (f"@{variant}" if variant else ""): (path, kind, variant) for path, kind, variant in ALSO}


def graphs(kit) -> set[str]:
    """All of their motions, and the shapes of every mouth there is."""
    return {a["model animation graph"].path for a in _actors(kit) if a["model animation graph"]} | set(lips.FACES) | set(MOVES)


def played(kit) -> tuple[set[tuple[str, str]], set[tuple[str, str]]]:
    """The effects and the lights they show, and what is heard in them."""
    shown, heard = set(), set()
    for name in FILMS:
        for scene in _scenes(kit, name):
            for shot in scene["shots"]:
                shown |= {("effect", e["effect"].path) for e in shot["effects"] if e["effect"]}
                heard |= {("sound", s["dialogue"].path) for s in shot["dialogue"] if s["dialogue"]} | {("sound", s["music/foley"].path) for s in shot["music"] if s["music/foley"]}
                for lit in shot["lighting"]:
                    shown |= {("light", l["light"].path) for l in _root(kit, f"{lit['lighting'].path}.new_cinematic_lighting")["dynamic lights"] if l["light"]}
    return shown, heard


def _short(values, digits: int = 5) -> list[float]:
    return [round(float(v), digits) for v in values]


def _look(ahead, up) -> list[float]:
    """The turn of a camera that looks along -z."""
    f, u = np.array(ahead, float), np.array(up, float)
    left = np.cross(u, f)
    left /= np.linalg.norm(left)
    f /= np.linalg.norm(f)
    return levels.quaternion(np.stack([f, left, np.cross(f, left)], 1))


def _light(kit, lit) -> dict[str, Any]:
    """How one of them is lit: what of the room's light is left, what is added all around him, and the lamps that go with him."""
    root = _root(kit, f"{lit['lighting'].path}.new_cinematic_lighting")
    out = {"on": lit["subject"], "marker": lit["marker"], "room": round(root["environmental lighting scale"], 4)}
    around = [{"way": _short((s["Direction"], s["Front-Back"])), "colour": _short(np.array(s["Color"]) * s["Intensity"]), "soft": round(s["Diffusion"], 4)}
              for s in root["sh lights"]]
    lamps = [{"way": _short((s["Direction"], s["Front-Back"])), "far": round(s["Distance"] * space.WU_TO_BLOCKS, 4), "flags": s["Flags"], "light": s["light"].path}
             for s in root["dynamic lights"] if s["light"]]
    return out | ({"around": around} if around else {}) | ({"lamps": lamps} if lamps else {})


def _fades(shot) -> list[list[float]]:
    out = []
    for at, block in ((0, shot["header"]), *((s["frame"], s["script"]) for s in shot["custom script"]), (shot["frame count"], shot["footer"])):
        for way, over in FADE.findall(bytes(block["script"]).decode("latin1")):
            out.append([at, int(way == "out"), round(float(over))])
    return out


def _says(written: dict[str, str], path: str) -> list[str]:
    """Who says a line, and what, as Halo's own subtitles have it."""
    line = path.rsplit("/", 1)[-1]
    return [SPEAKERS.get(line.rsplit("_", 1)[-1], ""), re.sub(r"(\|n|\s)+", " ", written[line]).strip()] if line in written else []


def export(kit, out: Path, name: str, shift) -> None:
    """Writes one. ``shift`` is how far the room was moved from where Halo has it."""
    path, room = _film(name), FILMS[name][1] if name in FILMS else ""
    level = _root(kit, f"{path}.cinematic")["scenario and zone set"]["scenario"].path
    flags = {f["name"]: f for f in _root(kit, f"{level}.scenario")["cutscene flags"]} if name in FILMS else {}  # the others play wherever they are put
    written = matches.words(kit, f"cinematics/subtitles/{WORDS[name]}") if name in WORDS else {}
    eye, scenes = [], []
    for scene in _scenes(kit, name):
        flag = flags.get(scene["anchor"], {"facing": (0.0, 0.0), "position": (0.0, 0.0, 0.0)})
        cast = [a for a in scene["objects"]]
        actors = [{"name": a["name"], "id": _id(a), "graph": a["model animation graph"].path, "motion": a["identifier"], "shots": a["shots active flags"]} for a in cast]
        shots = []
        for shot in scene["shots"]:
            row = {"frames": len(shot["frame data"]), "first": len(eye)}
            for picture in shot["frame data"]:
                p = picture["camera frame"]
                high = 2 * math.atan(math.tan(math.radians(p["horizontal field of view"]) / 2) / WIDE)
                eye.append([*space.points(p["camera position"])[0], *_look(p["camera forward"], p["camera up"]), high])
            if name in BORROWED:
                shots.append(row)
                continue
            row["light"] = [_light(kit, l) for l in shot["lighting"] if l["lighting"]]
            row["lines"] = [[d["frame"], d["dialogue"].path, *_says(written, d["dialogue"].path)] for d in shot["dialogue"] if d["dialogue"]]
            for line in row["lines"]:
                if len(line) == 4 and (mouth := lips.curves(kit, line[1])):
                    line.append(mouth)
            row["sounds"] = [[m["frame"], m["music/foley"].path] for m in shot["music"] if m["music/foley"]]
            row["effects"] = [{"at": e["frame"], "effect": e["effect"].path, "on": e["marker parent"], "marker": e["marker name"]} for e in shot["effects"] if e["effect"]]
            row["values"] = [{"on": v["object"], "name": v["function name"], "keys": [[k["frame"], round(k["value"], 4), round(k["interpolation time"] * RATE)] for k in v["keyframes"]]}
                             for v in shot["object functions"]]
            row["fades"] = _fades(shot)
            shots.append({k: v for k, v in row.items() if v or k in ("frames", "first")})
        turn = levels.quaternion(levels.turn(*(float(v) for v in flag["facing"]), 0.0))
        scenes.append({"name": scene["name"], "at": _short(space.points(flag["position"])[0] + np.array(shift), 3), "turn": turn, "actors": actors, "shots": shots})
    folder = out / "films"
    folder.mkdir(parents=True, exist_ok=True)
    files.put(folder / f"{name}.eye", np.array(eye, "<f4").tobytes())
    files.put(folder / f"{name}.json", json.dumps({"room": room, "scenes": scenes}, separators=(",", ":")))
