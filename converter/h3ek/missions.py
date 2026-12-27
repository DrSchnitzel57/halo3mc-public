"""What happens in a campaign level: Bungie's own scripts, and everybody and everything those can name.

``maps/<level>/mission.json``: the scripts as they were written, without the cinematics; squads and who is in them; what
each group is to do where (objectives and their tasks); and the points, flags and groups of devices.
What is said (``lines``), the names of its chapters and what is to be done are there by the names the scripts call them.
Places are in blocks, already moved as the level is; ways to look are Minecraft's yaw in degrees.
"""
from __future__ import annotations

import math
import re
from typing import Any

import numpy as np

from converter.h3ek import space
from converter.h3ek.tagfile import TagFile

#: Whom a task is for, as far as Bungie's levels use it.
FOR = {1: "leader", 2: "no_leader", 3: "arbiter", 4: "player_in_vehicle", 7: "sighted", 16: "flood", 20: "elite", 21: "jackal", 22: "grunt", 23: "hunter",
       24: "marine", 25: "flood_combat", 26: "flood_carrier", 28: "brute", 30: "bugger", 31: "flood_pure", 34: "ground_vehicle", 35: "scorpion", 36: "ghost",
       39: "wraith", 40: "phantom", 41: "pelican", 42: "banshee", 43: "hornet", 45: "prowler"}
#: How somebody comes: in the seat of a vehicle, or a vehicle without anybody.
SEATS = {1: "passenger", 2: "gunner", 3: "driver", 6: "empty", 7: "none"}
FOLLOW = {1: "player", 2: "squad", 3: "vehicle"}


def _path(palette, number: int) -> str:
    if not 0 <= number < len(palette):
        return ""
    ref = palette[number]
    ref = ref[next(iter(ref.keys()))]
    return ref.path if ref else ""


def _last(palette, number: int) -> str:
    return _path(palette, number).rpartition("/")[2]


def write(kit, scenario, shift: np.ndarray) -> dict[str, Any]:
    def place(p) -> list[float]:
        return [round(float(v), 2) for v in space.points(list(p)[:3])[0] + shift]

    def yaw(angle: float) -> float:
        return round((180.0 - math.degrees(angle) + 180.0) % 360.0 - 180.0, 1)

    out: dict[str, Any] = {}
    texts = []
    for file in scenario["source files"]:
        if "cinematic" in file["name"]:
            continue
        text = file["source"]
        text = bytes(text).decode("latin1") if isinstance(text, (bytes, bytearray)) else str(text)
        text = re.sub(r";\*.*?\*;", " ", text.rstrip("\0"), flags=re.S)
        texts.append("\n".join(re.sub(r"\s+", " ", re.sub(r";.*", "", line)).strip() for line in text.splitlines()))
    out["script"] = re.sub(r"\n+", "\n", "\n".join(texts))

    characters, weapons, vehicles, equipment = (scenario[k] for k in ("character palette", "weapon palette", "vehicle palette", "equipment palette"))
    objectives, groups = scenario["ai objectives"], scenario["squad groups"]
    out["groups"] = [[g["name"], g["parent"]] for g in groups]

    def who(row) -> dict[str, Any]:
        one = {"who": _last(characters, row["character type"]), "gun": _last(weapons, row["initial weapon"]), "second": _last(weapons, row["initial secondary weapon"]),
               "vehicle": _last(vehicles, row["vehicle type"]), "gear": _last(equipment, row["initial equipment"]), "script": row["Placement script"]}
        return {k: v for k, v in one.items() if v}

    out["squads"] = []
    for squad in scenario["squads"]:
        number = squad["initial objective"]
        tasks = objectives[number]["tasks"] if 0 <= number < len(objectives) else ()
        teams = []
        for team in squad["fire-teams"]:
            starts = []
            for start in team["starting locations"]:
                one = {"name": start["name"], "at": place(start["position"]), "yaw": yaw(start["facing (yaw, pitch)"][0]), **who(start),
                       "variant": start["vehicle variant name"], "seat": SEATS.get(start["seat type"], ""), "act": start["activity name"]}
                starts.append({k: v for k, v in one.items() if v != ""})
            teams.append({**who(team), "count": team["normal diff count"], "major": team["major upgrade"], "variant": team["vehicle variant"], "starts": starts})
        out["squads"].append({"name": squad["name"], "group": squad["parent"], "objective": number, "task": squad["initial task"] if squad["initial task"] < len(tasks) else -1,
                              "teams": teams})

    zones, spots = scenario["zones"], {}
    out["objectives"] = []
    for objective in objectives:
        tasks = []
        for task in objective["tasks"]:
            areas = []
            for row in task["areas"]:
                if not 0 <= row["zone"] < len(zones):
                    continue
                there = _areas(zones, row["zone"], place, spots)
                if there.get(row["area"]):
                    areas.append({"goal": row["area type"] == 2, "at": there[row["area"]]})
            scripts = [a["script source"] for a in task["activation script"] if a["script source"]]
            one = {"name": task["name"], "parent": task["parent"], "priority": task["priority"], "flags": task["flags"], "when": scripts[0] if scripts else "",
                   "follow": FOLLOW.get(task["follow"], ""), "leash": round(task["follow radius"] * space.WU_TO_BLOCKS, 1), "most": int(task["capacity"][1]),
                   "bodies": task["max body count"], "strength": round(task["min strength"], 2), "for": FOR.get(task["filter"], ""), "script": task["Command Script"],
                   "style": task["style"], "walks": task["movement"] == 1, "areas": areas}
            tasks.append({k: v for k, v in one.items() if v not in ("", 0, 0.0, False, []) or k in ("name", "parent", "priority")})
        out["objectives"].append({"name": objective["name"], "tasks": tasks})

    out["points"] = {}
    for data in scenario["scripting data"]:
        for group in data["point sets"]:
            for point in group["points"]:
                out["points"][f"{group['name']}/{point['name']}"] = place(point["position"])
    out["flags"] = {f["name"]: [*place(f["position"]), yaw(f["facing"][0])] for f in scenario["cutscene flags"]}
    # What the Chief begins with, and whoever comes along.
    profiles = {p["name"]: p for p in scenario["player starting profile"]}
    out["kits"] = [{"guns": [p[k].path.rsplit("/", 1)[-1] for k in ("primary weapon", "secondary weapon") if p[k]], "frag_grenade": p["starting fragmentation grenade count"],
                    "plasma_grenade": p["starting plasma grenade count"]} for p in (profiles.get("chief_1p_initial"), profiles.get("dervish_initial")) if p]
    # Scarabs have names of their own, which no squad knows.
    names = scenario["object names"]
    out["giants"] = {names[g["name"]]["name"]: place(g["object data"]["position"]) for g in scenario["giants"] if g["name"] >= 0} if "giants" in scenario.keys() else {}
    out["devices"] = [[g["name"], round(g["initial value"], 3), bool(g["flags"] & 1)] for g in scenario["device groups"]]
    out["switches"] = [[z["trigger volume"], z["begin zone set"], z["commit zone set"]] for z in scenario["zone set switch trigger volumes"]]
    out["volumes"] = [v["name"] for v in scenario["trigger volumes"]]
    out["sets"] = [z["name"] for z in scenario["zone sets"]]
    out["flocks"] = _flocks(kit, scenario, place, out["volumes"])
    out["titles"] = _strings(kit, scenario["chapter title text"])
    out["aims"] = _strings(kit, scenario["objectives"])
    out["lines"] = _lines(kit, scenario, out["script"])
    return out


def _lines(kit, scenario, script: str) -> dict[str, dict[str, Any]]:
    """What is said: in whose voices (by Halo's three letters for each), for how long, and in words."""
    words: dict[str, tuple[str, str]] = {}
    text = None
    for row in script.split("\n"):
        # Whoever wrote the scripts had each line printed before it was spoken.
        said = re.search(r'\(print "([^":]+): ?([^"]+)"', row)
        if said:
            text = re.sub(r"\s*\(.*", "", said[1]).strip().capitalize(), _written(said[2].strip())
        for name in re.findall(r"\(ai_play_line\w* .*?(\w+)\)", row):
            if text:
                words.setdefault(name, text)
            text = None
    out: dict[str, dict[str, Any]] = {}
    spoken = set(re.findall(r"\w+", script))
    # What only a cinematic says is not for here, and a few takes were left out of the kit.
    lines = [(line, [v for v in line["variants"] if v["sound"] and f"tags/{v['sound'].path}.sound" in kit.entries]) for row in scenario["mission dialogue"]
             for line in TagFile(kit.read(f"tags/{row['mission dialogue'].path}.ai_mission_dialogue")).root["lines"] if line["name"] in spoken]
    kit.extract([f"tags/{v['sound'].path}.sound" for _, says in lines for v in says])
    for line, says in lines:
        if says:
            one: dict[str, Any] = {"says": [[v["variant designation"], v["sound"].path, _seconds(kit, v["sound"].path)] for v in says]}
            if line["name"] in words:
                one["by"], one["text"] = words[line["name"]]
            out[line["name"]] = one
    return out


def _written(text: str) -> str:
    """The makers wrote without capitals."""
    text = re.sub(r"(^|[.!?] +)([a-z])", lambda m: m[1] + m[2].upper(), text)
    return re.sub(r"\b(i|chief|arbiter|truth|ark|flood|citadel|covenant|johnson|miranda|cortana|gravemind|oracle|prophet|brutes?|elites?|scarabs?|halo)\b",
                  lambda m: m[1].capitalize(), text)


def _seconds(kit, path: str) -> float:
    """How long somebody speaks: that is known even where the voice is not."""
    root = TagFile(kit.read(f"tags/{path}.sound")).root
    rate = {"22kHz": 22050, "44kHz": 44100, "32kHz": 32000, "48kHz": 48000}[root.option("sample rate")]
    for info in root["extra info"]:
        for take in info["language permutation info"]:
            for raw in take["raw info block"]:
                if raw["sample count"] > 0:
                    return round(raw["sample count"] / rate, 2)
    return 2.0


def _flocks(kit, scenario, place, volumes: list[str]) -> list[dict[str, Any]]:
    """Machines that only fly about in the distance: some fight each other, some are on their way from here to there."""
    out, big = [], space.WU_TO_BLOCKS
    for f in scenario["flocks"]:
        who = _last(scenario["creature palette"], f["boid creature"]).removeprefix("lod_").removesuffix("_friendly")
        how = TagFile(kit.read(f"tags/{_path(scenario['flock palette'], f['flock definition'])}.flock")).root
        if who not in ("banshee", "hornet", "pelican", "phantom"):
            continue
        out.append({"name": f["flock name"], "who": who, "many": list(f["boid count"]), "within": volumes[f["bounding volume"]] if f["bounding volume"] >= 0 else "",
                    "from": [place(s["position"]) for s in f["sources"]], "to": [place(s["position"]) for s in f["sinks"]],
                    "every": [round(v, 3) for v in f["production frequency bounds"]], "grows": round(f["source scale to 0 radius"] * big, 1),
                    "against": scenario["flocks"][f["enemy flock"]]["flock name"] if f["enemy flock"] >= 0 else "", "kills": round(how["target kill chance"], 3)})
    return out


def sounds(told: dict[str, Any]) -> list[tuple[str, str]]:
    """What is heard in a level because its scripts say so: the kind of each and its path."""
    found = {("sound", say[1]) for line in told["lines"].values() for say in line["says"]}
    for word, path in re.findall(r'\((sound_\w+)\s+"?([\w\\/]+)', told["script"]):
        if "\\" in path:
            found.add(("sound_looping" if "looping" in word else "sound", path.replace("\\", "/")))
    return sorted(found)


def _strings(kit, ref) -> dict[str, str]:
    """What a list of strings says in English."""
    if not ref:
        return {}
    root = TagFile(kit.read(f"tags/{ref.path}.multilingual_unicode_string_list")).root
    data = root["string data utf8"]
    out = {}
    for row in root["string references"]:
        at = row["english offset"]
        if at >= 0:
            out[row["string id"]] = data[at:data.index(b"\0", at)].decode("utf-8").strip()
    return out


def _areas(zones, number: int, place, known: dict[int, dict]) -> dict[int, list[list[float]]]:
    """The spots of each area of a zone."""
    zone = zones[number]
    if number not in known:
        spots: dict[int, list] = {}
        for row in zone["firing positions"]:
            spots.setdefault(row["area"], []).append(place(row["position (local)"]))
        known[number] = spots
    return known[number]
