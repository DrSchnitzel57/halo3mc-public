"""Halo's matches: its game types with every rule, what the announcer says about what, medals, and where one comes back.

``match.json``: ``kinds`` (game type -> its variants with all their rules), ``traits`` (what a player can do, by name),
``events`` (what happened -> who is told what, with which words and medal), ``states`` (what stands at the edge of the
screen), ``back`` (what draws people to or keeps them from a place to come back at; lengths in blocks), ``teams`` and
``words``.
"""
from __future__ import annotations

from typing import Any

from converter.h3ek import space
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.tagfile import Block, Struct, TagFile, TagRef

GLOBALS = "tags/multiplayer/multiplayer_globals.multiplayer_globals"
SETTINGS = "tags/multiplayer/game_engine_settings.game_engine_settings_definition"
TEXTS = ("multiplayer/in_game_multiplayer_messages", "multiplayer/global_multiplayer_messages")
KINDS = ("slayer", "oddball", "ctf", "assault", "infection", "koth", "territories", "juggernaut", "vip")
EVENTS = {"general": "general events", "flavor": "flavor events", "slayer": "slayer events", "ctf": "ctf events", "oddball": "oddball events",
          "koth": "king events", "vip": "vip events", "juggernaut": "juggernaut events", "territories": "territories events", "assault": "assault events",
          "infection": "infection events"}
#: What draws people near, by Bungie's short names.
PULLS = {"ef": "crowd", "eb": "enemy", "ab": "ally", "sab": "chosen", "dt": "dead", "koth": "hill", "ob": "ball", "ctf": "flag", "tera": "ours", "tere": "theirs",
         "infh": "human", "infz": "zombie", "vip": "vip"}
_LONG = ("radius", "height", "range", "distance", "velocity", "offset")


def words(kit: H3EKArchive, path: str) -> dict[str, str]:
    root = TagFile(kit.read(f"tags/{path}.multilingual_unicode_string_list")).root
    data, out = bytes(root["string data utf8"]), {}
    for row in root["string references"]:
        at = row["english offset"]
        if at >= 0:
            out[row["string id"]] = data[at:data.index(b"\0", at)].decode("utf-8", "replace")
    return out


def _plain(row: Struct) -> dict[str, Any]:
    """Every rule of a variant or a set of traits, by its plain name; blocks of one are opened out."""
    out: dict[str, Any] = {}
    for field in row.definition.fields:
        name = field.name
        if not name:
            continue
        value = row[name]
        if isinstance(value, Block):
            if name.endswith(("options", "traits")) and len(value) <= 1:
                for one in value:
                    inner = _plain(one)
                    out[name.replace(" ", "_")] = inner
            elif len(value):
                out[name.replace(" ", "_")] = [_plain(one) for one in value]
            continue
        if isinstance(value, Struct):
            out.update(_plain(value))
            continue
        if isinstance(value, TagRef):
            value = value.path
        elif "enum" in field.type:
            value = row.option(name)
        elif "flags" in field.type:
            value = row.option(name)
        if value not in ("", None, []) and not isinstance(value, (bytes, bytearray)):
            out[name.replace(" ", "_")] = round(value, 5) if isinstance(value, float) else value
    return out


def describe(kit: H3EKArchive) -> dict[str, Any]:
    root = TagFile(kit.read(GLOBALS)).root
    world, now = root["universal"][0], root["runtime"][0]
    texts: dict[str, str] = {}
    for path in TEXTS:
        texts |= words(kit, path)
    out: dict[str, Any] = {"events": {}, "words": texts}
    for name, block in EVENTS.items():
        rows = []
        for row in now[block]:
            sound = row["sound"]
            entry = {"what": row.option("event"), "to": row.option("audience")}
            for key, value in (("text", texts.get(row["display string"], "")), ("medal", row["medal award"]), ("sound", sound.path if sound else ""),
                               ("context", row.option("display context"))):
                if value:
                    entry[key] = value
            rows.append(entry)
        out["events"][name] = rows
    out["states"] = [{"state": r.option("state"), "alone": texts.get(r["ffa message"], ""), "team": texts.get(r["team message"], "")}
                     for r in now["state responses"]]
    fixed = now["multiplayer constants"][0]
    back: dict[str, Any] = {}
    for short, name in PULLS.items():
        pull = {}
        for key in fixed.keys():
            if key.startswith(short + " "):
                what = key[len(short) + 1:]
                what = {"full weight radius": "whole", "fall-off radius": "fades", "weight": "weight"}.get(what, "up" if "upper" in what else "down")
                pull[what] = round(fixed[key] * (1 if what == "weight" else space.WU_TO_BLOCKS), 3)
        back[name] = pull
    for block in ("weapon influencers", "vehicle influencers", "projectile influencers", "equipment influencers"):
        rows = []
        for row in fixed[block]:
            entry = {}
            for key in row.keys():
                value = row[key]
                if isinstance(value, TagRef):
                    entry["what"] = value.path
                elif isinstance(value, float) and value:
                    entry[key.replace(" ", "_").replace("-", "_")] = round(value * (space.WU_TO_BLOCKS if any(w in key for w in _LONG) else 1), 3)
            rows.append(entry)
        back[block.split()[0] + "s"] = rows
    back["dead_for"] = fixed["dead teammate influence duration"]
    back["chance"] = fixed["maximum random spawn bias"]
    back["return_distance"] = round(fixed["flag return distance"] * space.WU_TO_BLOCKS, 3)
    back["contest_near"] = round(fixed["flag-contest inner radius"] * space.WU_TO_BLOCKS, 3)
    back["contest_far"] = round(fixed["flag-contest outer radius"] * space.WU_TO_BLOCKS, 3)
    out["back"] = back
    out["bomb"] = [fixed[k].path for k in ("bomb explode effect", "bomb explode dmg effect") if fixed[k]]
    out["teams"] = [[round(float(c), 4) for c in row["color"]] for row in world["team colors"]]
    out["sets"] = {"weapons": [_plain(r) for r in world["weapon sets"]], "vehicles": [_plain(r) for r in world["vehicle sets"]],
                   "weapon_names": {r["name"]: r["weapon tag"].path for r in world["weapon selections"] if r["weapon tag"]},
                   "vehicle_names": {r["name"]: r["vehicle tag"].path for r in world["vehicle selections"] if r["vehicle tag"]}}
    rules = TagFile(kit.read(SETTINGS)).root
    out["traits"] = {row["name"]: {k: v for k, v in _plain(row).items() if k != "name"} for row in rules["player traits"]}
    out["kinds"] = {}
    for kind in KINDS:
        rows = []
        for row in rules[f"{kind} variants"]:
            one = _plain(row)
            one["title"] = texts.get(one.get("localizable_name", ""), "")
            one["about"] = texts.get(one.get("localizable_description", ""), "")
            rows.append(one)
        out["kinds"][kind] = rows
    return out


def sounds(text: dict[str, Any]) -> set[str]:
    """What is heard at one event or another of a match."""
    return {e["sound"] for rows in text["events"].values() for e in rows if e.get("sound")}
