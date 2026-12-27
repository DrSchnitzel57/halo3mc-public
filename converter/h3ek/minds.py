"""How everybody thinks and what everybody says: ``minds.json``.

``character`` tags hold what a kind of fighter is like: how far he sees, when he takes cover, how he uses
each weapon. A tag leaves out what it takes over from its parent, block by block, so the game walks up the
parents when it looks for one. ``style`` tags list the behaviours a character has at all. The ``globals`` say
what makes a fighter feel in danger, and how much.

``ai_dialogue_globals`` says which words belong to what happens in a fight, who says them, how often and who
answers; ``dialogue`` tags give each voice its sounds.
"""
from __future__ import annotations

from typing import Any

from converter.h3ek.archive import H3EKArchive
from converter.h3ek.armory import plain
from converter.h3ek.tagfile import TagFile

_C = "objects/characters/"

#: the game's id -> its character
CHARACTERS = {
    "grunt": _C + "grunt/ai/grunt", "grunt_major": _C + "grunt/ai/grunt_major", "grunt_ultra": _C + "grunt/ai/grunt_ultra",
    "grunt_heavy": _C + "grunt/ai/grunt_heavy",
    "jackal": _C + "jackal/ai/jackal", "jackal_major": _C + "jackal/ai/jackal_major", "jackal_sniper": _C + "jackal/ai/jackal_sniper",
    "elite": _C + "elite/ai/elite", "elite_major": _C + "elite/ai/elite_major", "elite_specops": _C + "elite/ai/elite_specops",
    "elite_stealth": _C + "elite/ai/elite_specops", "elite_specops_commander": _C + "elite/ai/elite_specops_commander",
    "arbiter": _C + "dervish/ai/dervish",
    "brute": _C + "brute/ai/brute", "brute_major": _C + "brute/ai/brute_major", "brute_ultra": _C + "brute/ai/brute_ultra",
    "brute_captain": _C + "brute/ai/brute_captain", "brute_captain_major": _C + "brute/ai/brute_captain_major",
    "brute_captain_ultra": _C + "brute/ai/brute_captain_ultra", "brute_stalker": _C + "brute/ai/brute_stalker",
    "brute_bodyguard": _C + "brute/ai/brute_bodyguard", "brute_jumppack": _C + "brute/ai/brute_jumppack",
    "brute_chieftain": _C + "brute/ai/brute_chieftain_armor", "brute_chieftain_weapon": _C + "brute/ai/brute_chieftain_weapon",
    "hunter": _C + "hunter/ai/hunter", "drone": _C + "bugger/ai/bugger", "drone_major": _C + "bugger/ai/bugger_major",
    "marine": _C + "marine/ai/marine", "marine_female": _C + "marine/ai/marine_female", "marine_sgt": _C + "marine/ai/marine_sgt",
    "marine_pilot": _C + "marine/ai/marine_pilot", "marine_johnson": _C + "marine/ai/marine_johnson",
    "odst": _C + "marine/ai/marine_odst", "odst_sgt": _C + "marine/ai/marine_odst_sgt", "naval_officer": _C + "marine/ai/naval_officer",
    "worker": _C + "civilians/worker/ai/worker",
    "flood": _C + "floodcombat_human/ai/flood_combat_human", "flood_combat_human": _C + "floodcombat_human/ai/flood_combat_human",
    "flood_combat_elite": _C + "floodcombat_elite/ai/floodcombat_elite",
    "flood_combat_elite_shielded": _C + "floodcombat_elite/ai/floodcombat_elite_shielded",
    "flood_combat_brute": _C + "floodcombat_brute/ai/floodcombat_brute", "flood_infection": _C + "flood_infection/ai/flood_infection",
    "flood_carrier": _C + "floodcarrier/ai/flood_carrier", "flood_pure_stalker": _C + "flood_stalker/ai/flood_pureform_stalker",
    "flood_pure_ranged": _C + "flood_ranged/ai/flood_pureform_ranged", "flood_pure_tank": _C + "flood_tank/ai/flood_pureform_tank",
    "sentinel": _C + "sentinel_aggressor/ai/sentinel_aggressor", "sentinel_major": _C + "sentinel_aggressor/ai/sentinel_aggressor_major",
    "sentinel_captain": _C + "sentinel_aggressor/ai/sentinel_aggressor_captain",
    "sentinel_constructor": _C + "sentinel_constructor/ai/sentinel_constructor",
    "monitor": _C + "monitor/ai/monitor", "guilty_spark": _C + "monitor/ai/monitor_combat",
    "scarab": "objects/giants/scarab/ai/scarab", "auto_turret": "objects/equipment/autoturret/autoturret",
    "mounted_gun": "ai/generic_turret",  # whoever works the guns nobody sits at: a Phantom's chin gun, the one on a Scarab's back
}

_VOICES = "tags/sound/dialog/combat/"
#: What the tools keep for themselves.
_LEAVE = {"behavior_list", "start_index_postprocess", "length_postprocess", "reflexive_postprocess", "campaign_metagame_bucket",
          "activity_objects", "sample_line", "name"}


def _tag(ref: str | None) -> str | None:
    return ref.rsplit(".", 1)[0] if ref else None


def _clean(value: Any) -> Any:
    if isinstance(value, dict):
        return {k: _clean(v) for k, v in value.items() if k not in _LEAVE and not k.endswith("_postprocess")}
    if isinstance(value, list):
        return [_clean(v) for v in value]
    return value


def _style(kit: H3EKArchive, path: str) -> dict[str, Any]:
    row = plain(TagFile(kit.read(f"tags/{path}.style")).root)
    can = sorted({b for k, v in row.items() if k.startswith("behaviors") for b in v})
    moves = sorted({m for s in row.get("special_movement", []) for v in s.values() for m in v})
    return {k: v for k, v in {"attitude": row.get("attitude"), "decay": row.get("combat_status_decay_options"),
                              "all": "new_behaviors_default_to_on" in (row.get("style_control") or ()), "can": can, "moves": moves}.items() if v}


def build(kit: H3EKArchive) -> tuple[dict[str, Any], set[str], list[str]]:
    """``minds.json``, the sounds it speaks with, and what is wrong with it."""
    problems: list[str] = []
    characters: dict[str, Any] = {}
    styles: dict[str, Any] = {}

    def character(path: str) -> None:
        if path in characters:
            return
        name = f"tags/{path}.character"
        if name not in kit.entries:
            problems.append(f"character {path} is not in the kit")
            return
        row = plain(TagFile(kit.read(name)).root)
        parent, style = _tag(row.pop("parent_character", None)), _tag(row.pop("style", None))
        out = characters[path] = _clean({k.removesuffix("_properties"): v for k, v in row.items()})
        out["major"] = _tag(out.pop("major_character", None))
        out["unit"] = _tag(out.get("unit"))
        if parent:
            out["parent"] = parent
            character(parent)
        if style:
            out["style"] = style
            if style not in styles:
                styles[style] = _style(kit, style)
        for key in [k for k, v in out.items() if v is None]:
            del out[key]

    ids = {}
    for name, path in CHARACTERS.items():
        character(path)
        if path in characters:
            ids[name] = path

    everything = TagFile(kit.read("tags/globals/globals.globals")).root
    rules = _clean(plain(everything["ai globals"][0]))
    # How much harder each level makes them; a number left out is nought.
    rules["difficulty"] = {}
    for key, value in plain(everything["difficulty"][0]).items():
        level, _, what = key.partition("_")
        rules["difficulty"].setdefault({"hard": "heroic", "imposs": "legendary"}.get(level, level), {})[what] = value
    for row in rules.get("global_styles", []):
        path = _tag(row["style"])
        styles[path] = _style(kit, path)

    says = _clean(plain(TagFile(kit.read("tags/ai/ai_dialogue_globals.ai_dialogue_globals")).root))
    words = [v["vocalization"] for v in says["vocalizations"]]
    speech = {
        "strike": says.get("strike_delay_bounds", [3.5, 7.0]), "remind": says.get("remind_delay", 17.0),
        "words": {v.pop("vocalization"): v for v in says["vocalizations"]},
        "rules": [{k: v for k, v in p.items() if k not in ("vocalization_index",) and v not in ("none", "any")} for p in says["patterns"]],
    }
    for row in speech["words"].values():
        up = row.pop("parent_index", -1)
        if isinstance(up, int) and up >= 0:
            row["parent"] = words[up]
        for k in [k for k, v in row.items() if v == "none" or k == "proxy_dialogue_index"]:
            del row[k]
    kinds = TagFile(kit.read("tags/ai/ai_dialogue_globals.ai_dialogue_globals")).root["patterns"][0].options("dialogue type")
    speech["types"] = [k.replace(" ", "_") for k in kinds]

    voices, sounds, letters = {}, set(), {}
    for name in sorted(n for n in kit.entries if n.startswith(_VOICES) and n.endswith(".dialogue")):
        voice = name.removeprefix(_VOICES).removesuffix(".dialogue")
        rows = plain(TagFile(kit.read(name)).root).get("vocalizations", [])
        lines = {r["vocalization"]: _tag(r["sound"]) for r in rows if r.get("sound") and r.get("vocalization")}
        voices[voice] = lines
        letters[voice] = TagFile(kit.read(name)).root["mission dialogue designator"]
    used = {v["dialogue"].rsplit("/", 1)[-1].split(".")[0] for c in characters.values() for b in c.get("voice", []) for v in b.get("voices", [])
            if v.get("dialogue")}
    voices = {k: v for k, v in voices.items() if k in used}
    for lines in voices.values():
        sounds |= set(lines.values())
    return {"rules": rules, "ids": ids, "characters": characters, "styles": styles, "speech": speech, "voices": voices,
            "letters": {k: letters[k] for k in voices if letters[k]}}, sounds, problems
