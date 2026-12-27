"""Whom Bungie's own missions send into a fight, and with what.

``crews.json`` holds two things. ``carries``: how often each kind of creature starts with each weapon, counted over all
missions; an empty name is one that comes with bare hands. ``scarab``: per mission, the squads that are placed on the
machine itself: which creatures, with which weapons, and every spot they start at, in blocks on the machine as it was
built (right of the middle, up from the machine's origin, back) with the way they face in degrees to the right of
straight ahead.
"""
from __future__ import annotations

import math
import re
from collections import Counter, defaultdict
from typing import Any

from converter.h3ek import space
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.minds import CHARACTERS
from converter.h3ek.tagfile import TagFile

#: The missions with a Scarab one can board, and the squads their scripts place on it.
SCARABS = {
    "voi": ("040_voi", ("lakebed_b_scarab_brutes", "lakebed_b_scarab_brutes02", "lakebed_b_scarab_grunts")),
    "waste": ("070_waste", ("cov_bb_scarab_brt_pck_0", "cov_bb_scarab_jackals_0", "cov_bb_scarab_jackals_1",
                            "cov_bb_scarab_snipers")),
}
_HULL = "tags/objects/giants/scarab/scarab.render_model"


#: Characters of the missions that are not in the game by themselves, and whom their weapons count for.
_ALSO = {"brute_phantom": "brute", "flood_combat_human": "flood_combat_human"}


def _carries(kit: H3EKArchive, who: dict[str, str], weapons: dict[str, str]) -> dict[str, dict[str, int]]:
    """How many of each kind start with each weapon."""
    out: dict[str, Counter[str]] = defaultdict(Counter)
    for name in sorted(n for n in kit.entries if re.fullmatch(r"tags/levels/solo/(\w+)/\1\.scenario", n)):
        g = TagFile(kit.read(name), name).root
        people = [c["reference"].path for c in g["character palette"]]
        guns = [w["name"].path for w in g["weapon palette"]]
        for team in (t for s in g["squads"] for t in s["fire-teams"]):
            usual, kind, spots = int(team["initial weapon"]), int(team["character type"]), list(team["starting locations"])
            for spot in spots[:max(1, int(team["normal diff count"]) or len(spots))]:
                own, gun = int(spot["character type"]), int(spot["initial weapon"])
                own, gun = own if own >= 0 else kind, gun if gun >= 0 else usual
                if not 0 <= own < len(people):
                    continue
                path = people[own].removesuffix("_no_grenade")
                creature = who.get(path) or _ALSO.get(path.rsplit("/", 1)[-1])
                held = weapons.get(guns[gun].removesuffix("_undeployed")) if 0 <= gun < len(guns) else ""
                if creature and held is not None:
                    out[creature][held] += 1
    return {k: dict(v.most_common()) for k, v in sorted(out.items())}


def build(kit: H3EKArchive, weapons: dict[str, str]) -> tuple[dict[str, Any], list[str]]:
    """``crews.json``; ``weapons`` maps a weapon's kit path to the game's own name for it."""
    problems: list[str] = []
    who = {path: name for name, path in reversed(CHARACTERS.items())}
    root = TagFile(kit.read(_HULL)).root["nodes"][0]["default translation"]
    out: dict[str, Any] = {}
    for mission, (level, names) in SCARABS.items():
        path = f"tags/levels/solo/{level}/{level}.scenario"
        if path not in kit.entries:
            problems.append(f"mission {level} is not in the kit")
            continue
        g = TagFile(kit.read(path), level).root
        people = [who.get(c["reference"].path, "") for c in g["character palette"]]
        guns = [weapons.get(w["name"].path, "") for w in g["weapon palette"]]
        squads = {s["name"]: s for s in g["squads"]}

        def gun(row: Any, otherwise: str = "") -> str:
            i = int(row["initial weapon"])
            return guns[i] if 0 <= i < len(guns) else otherwise

        teams = []
        for name in names:
            for team in squads[name]["fire-teams"] if name in squads else ():
                usual, kind = gun(team), int(team["character type"])
                posts = []
                for spot in team["starting locations"]:
                    x, y, z = spot["position"]  # right, forward and up of the hull's own bone
                    s = space.WU_TO_BLOCKS
                    face = (90.0 - math.degrees(spot["facing (yaw, pitch)"][0]) + 180.0) % 360.0 - 180.0
                    posts.append({"at": [round((x + root[0]) * s, 3), round((z + root[2]) * s, 3), round(-(y - root[1]) * s, 3)],
                                  "face": round(face, 1), **({"gun": gun(spot)} if gun(spot, usual) != usual else {})})
                if posts and 0 <= kind < len(people) and people[kind]:
                    teams.append({"who": people[kind], "count": int(team["normal diff count"]) or len(posts), "gun": usual, "posts": posts})
                else:
                    problems.append(f"{level}: nobody known in {name}")
        out[mission] = teams
    return {"scarab": out, "carries": _carries(kit, who, weapons)}, problems
