#!/usr/bin/env python3
"""Generate the survival crafting pack: gun/grenade recipes + recipe-book advancements.

Everything is made of what Minecraft has anyway, and the steps are those of its own tools:

  copper    (furnace + one ore)      UNSC sidearms
  iron      (smelted ore)            UNSC core guns, early Covenant, detached turret
  diamond   (deepslate layer)        precision and plasma repeaters
  nether    (Nether bricks)          Brute forging
  netherite (ancient debris)         heavies and energy melee
  end       (end rod, End city)      Sentinel (Forerunner) tech

Discovery model = the exact vanilla pattern: every recipe has an advancement under
``advancement/recipes/`` parented to ``minecraft:recipes/root`` whose criterion is
``inventory_changed`` on the tier's key material (rearms key on the gun itself), so the
recipe book reveals each build on acquiring its tier material or the finished weapon.

Rearm recipes (gun + one cheap material -> fresh gun) are how a survival player refills
the finite per-stack reserve: vanilla crafting hands back a fresh ItemStack, and
``HaloWeaponItem.components()`` defaults that stack to a full magazine + full reserve
(heat and the overheat latch clear too).  Melee guns have no magazine and no heat, so
they deliberately have NO rearm recipe.

Run from anywhere; writes only under ``fabric/src/main/resources/data/halo3mc``:

    python3 tools/survival_recipes.py

The committed JSON is what ships; ``HaloSurvivalRecipesTest`` audits it, and
``HaloSurvivalCraftGameTest`` proves it loads and crafts on a live server.
"""

from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "fabric" / "src" / "main" / "resources" / "data" / "halo3mc"

V = lambda name: f"minecraft:{name}"  # noqa: E731  vanilla material ids
H = lambda name: f"halo3mc:{name}"    # noqa: E731  our weapon ids

# Advancement key material per tier (the item that makes the tier's recipes appear in
# the recipe book). Rearms key on the gun itself.
GATES = {
    "copper": V("copper_ingot"),
    "iron": V("iron_ingot"),
    "diamond": V("diamond"),
    "nether": V("nether_bricks"),
    "netherite": V("netherite_ingot"),
    "end": V("end_rod"),
}

# Rearm material per family: UNSC re-arms on one iron ingot (magnum/SMG on copper, so a
# rearm never costs more than the gun itself), Covenant guns swap one amethyst power cell.
REARM = {
    "unsc-light": V("copper_ingot"),
    "unsc": V("iron_ingot"),
    "covenant": V("amethyst_shard"),
}

# id -> (tier, rearm family or None for melee, pattern, key).  Patterns use plain
# 26.3 crafting_shaped syntax; ' ' is an empty cell.  Costs scale with how much a gun holds:
# high-capacity guns sit a tier above scarce single-shot ones.
BUILD = {
    # copper - starter tier: one furnace, natural day-one ore. (The classic column shape
    # is vanilla's sword pattern - the 2x2 keeps the fixture grid unambiguous, verified
    # by tools/survival_recipes_scan.py against every 26.3 vanilla recipe.)
    "magnum": ("copper", "unsc-light",
               ["CS", "CC"], {"C": V("copper_ingot"), "S": V("stick")}),
    "smg": ("copper", "unsc-light",
            ["CC", "SC"], {"C": V("copper_ingot"), "S": V("stick")}),
    # iron - UNSC core
    "assault_rifle": ("iron", "unsc",
                      ["IC", "IS"], {"I": V("iron_ingot"), "C": V("copper_ingot"),
                                     "S": V("stick")}),
    "shotgun": ("iron", "unsc",
                ["IG", "IS"], {"I": V("iron_ingot"), "G": V("gunpowder"),
                               "S": V("stick")}),
    "battle_rifle": ("iron", "unsc",
                     ["IR", "II"], {"I": V("iron_ingot"), "R": V("redstone")}),
    "detached_turret": ("iron", "unsc",
                        ["IC", "IR"], {"I": V("iron_ingot"), "C": V("copper_ingot"),
                                       "R": V("redstone")}),
    # iron - early Covenant (alien crystal + common metal)
    "carbine": ("iron", "covenant",
                ["IQ", "AI"], {"I": V("iron_ingot"), "Q": V("quartz"),
                               "A": V("amethyst_shard")}),
    "plasma_pistol": ("iron", "covenant",
                      ["AC", "GA"], {"A": V("amethyst_shard"), "C": V("copper_ingot"),
                                     "G": V("gold_ingot")}),
    # diamond - power weapons, precision and plasma repeaters
    "rocket_launcher": ("diamond", "unsc",
                        ["DG", "GR", "ID"], {"D": V("diamond"), "I": V("iron_ingot"),
                                             "G": V("gunpowder"), "R": V("redstone")}),
    "sniper_rifle": ("diamond", "unsc",
                     ["DD", "SI"], {"D": V("diamond"), "I": V("iron_ingot"),
                                    "S": V("stick")}),
    "plasma_rifle": ("diamond", "covenant",
                     ["AD", "AA"], {"A": V("amethyst_shard"), "D": V("diamond")}),
    "needler": ("diamond", "covenant",
                ["AA", "AD"], {"A": V("amethyst_shard"), "D": V("diamond")}),
    "spiker": ("diamond", "covenant",
               ["AI", "DI", "AA"], {"A": V("amethyst_shard"), "I": V("iron_ingot"),
                                    "D": V("diamond")}),
    "beam_rifle": ("diamond", "covenant",
                   ["AD", "DQ"], {"A": V("amethyst_shard"), "D": V("diamond"),
                                  "Q": V("quartz")}),
    # nether - Brute forging (smelted netherrack + crystals)
    "brute_shot": ("nether", "covenant",
                   ["AK", "KI", "AI"], {"A": V("amethyst_shard"),
                                        "K": V("nether_bricks"),
                                        "I": V("iron_ingot")}),
    "mauler": ("nether", "covenant",
               ["AI", "KA"], {"A": V("amethyst_shard"), "I": V("iron_ingot"),
                              "K": V("nether_bricks")}),
    "fuel_rod_gun": ("nether", "covenant",
                     ["MM", "KK", "II"], {"M": V("magma_cream"),
                                          "K": V("nether_bricks"),
                                          "I": V("iron_ingot")}),
    "plasma_cannon": ("nether", "covenant",
                      ["AK", "MI", "AI"], {"A": V("amethyst_shard"),
                                           "K": V("nether_bricks"),
                                           "M": V("magma_cream"),
                                           "I": V("iron_ingot")}),
    # netherite - heavies and energy melee
    "spartan_laser": ("netherite", "unsc",
                      ["IN", "IB"], {"N": V("netherite_ingot"), "I": V("iron_ingot"),
                                     "B": V("blaze_rod")}),
    "missile_pod": ("netherite", "unsc",
                    ["GG", "IN", "IN"], {"G": V("gunpowder"), "I": V("iron_ingot"),
                                         "N": V("netherite_ingot")}),
    "flamethrower": ("netherite", "unsc",
                     ["NB", "FI"], {"N": V("netherite_ingot"), "B": V("blaze_rod"),
                                    "F": V("flint"), "I": V("iron_ingot")}),
    "energy_sword": ("netherite", None,
                     ["AB", "AB", "AN"], {"A": V("amethyst_shard"),
                                          "B": V("blaze_rod"),
                                          "N": V("netherite_ingot")}),
    "gravity_hammer": ("netherite", None,
                       ["ON", "NK", "II"], {"O": V("obsidian"),
                                            "N": V("netherite_ingot"),
                                            "K": V("nether_bricks"),
                                            "I": V("iron_ingot")}),
    # end - Forerunner/Sentinel tech, the top gate
    "sentinel_beam": ("end", "covenant",
                      ["NE", "AA", "AE"], {"A": V("amethyst_shard"),
                                           "E": V("end_rod"),
                                           "N": V("netherite_ingot")}),
}

# Grenades: cheap consumables keyed to their propellant fiction (all ordinary drops).
GRENADES = {
    "frag_grenade": ([V("gunpowder"), V("iron_ingot")], V("gunpowder")),
    "plasma_grenade": ([V("amethyst_shard"), V("gunpowder")], V("amethyst_shard")),
    "spike_grenade": ([V("amethyst_shard"), V("iron_ingot"), V("gunpowder")],
                      V("amethyst_shard")),
    "firebomb_grenade": ([V("magma_cream"), V("gunpowder")], V("magma_cream")),
}

MELEE_IDS = {"energy_sword", "gravity_hammer"}
ALL_WEAPON_IDS = list(BUILD)

# Survival balance defaults. Each line uses a vanilla-only frame and a distinct
# core. No site unlock or other Halo item is needed to start this crafting tree.
DEVICES = {
    "bubble_shield": "amethyst_shard",
    "regenerator": "gold_ingot",
    "power_drainer": "quartz",
    "trip_mine": "gunpowder",
    "flare": "magma_cream",
    "radar_jammer": "copper_ingot",
    "grav_lift": "blaze_rod",
    "deployable_cover": "iron_ingot",
    "auto_turret": "diamond",
    "active_camo": "end_rod",
    "invincibility": "netherite_ingot",
}

VEHICLES = {
    "mongoose": "copper_ingot",
    "warthog": "gold_ingot",
    "ghost": "amethyst_shard",
    "chopper": "nether_bricks",
    "scorpion": "obsidian",
    "wraith": "magma_cream",
    "hornet": "diamond",
    "gauss_hog": "quartz",
    "shade": "blaze_rod",
    "prowler": "end_rod",
    "elephant": "iron_ingot",
    "banshee": "phantom_membrane",
}
# What is heavy takes a frame of whole blocks.
HEAVY = {"scorpion", "wraith", "hornet", "elephant"}


def _advancement(gate: str, name: str, recipe: str, criterion_item: str) -> dict:
    """Vanilla's own recipe-unlock pattern (cf. data/minecraft/advancement/recipes/).
    `gate` is the folder (vanilla's "name" field doubles as the tier/gate group); a rearm
    gates on HOLDING the gun, never on the tier material."""
    advancement = {
        "parent": "minecraft:recipes/root",
        "criteria": {
            "has_the_recipe": {
                "conditions": {"recipes": recipe},
                "trigger": "minecraft:recipe_unlocked",
            },
            f"has_{gate}": {
                "conditions": {"items": [{"items": criterion_item}]},
                "trigger": "minecraft:inventory_changed",
            },
        },
        "requirements": [[f"has_the_recipe", f"has_{gate}"]],
        "rewards": {"recipes": [recipe]},
    }
    if name in BUILD:
        # A starter or recovered weapon must reveal its build, not just its rearm.
        advancement["criteria"]["has_the_gun"] = {
            "conditions": {"items": [{"items": recipe}]},
            "trigger": "minecraft:inventory_changed",
        }
        advancement["requirements"][0].append("has_the_gun")
    return advancement


def build_outputs() -> dict[str, tuple[dict, dict]]:
    """Every shipped (recipe JSON, advancement JSON) pair, keyed by recipe file name."""
    out: dict[str, tuple[dict, dict]] = {}
    for wid, (tier, rearm_family, pattern, key) in BUILD.items():
        recipe = H(wid)
        out[wid] = (
            {"type": "minecraft:crafting_shaped", "category": "equipment",
             "key": key, "pattern": pattern, "result": {"id": recipe}},
            _advancement(tier, wid, recipe, GATES[tier]),
        )
        if wid not in MELEE_IDS:
            material = REARM[rearm_family]
            out[f"{wid}_rearm"] = (
                # The very same gun, whatever it is besides, with nothing said about its rounds: that is a full one.
                {"type": "minecraft:crafting_transmute", "category": "equipment",
                 "input": recipe, "material": material,
                 "result": {"id": recipe, "components": {"!halo3mc:weapon_state": {}}}},
                # Holding the GUN reveals its rearm line; the build stays on the tier gate.
                _advancement("hold_gun", f"{wid}_rearm", H(f"{wid}_rearm"), recipe),
            )
    for gid, (ingredients, gate) in GRENADES.items():
        recipe = H(gid)
        out[gid] = (
            {"type": "minecraft:crafting_shapeless", "category": "equipment",
             "ingredients": ingredients, "result": {"id": recipe, "count": 2}},
            _advancement(f"{gid}_material", gid, recipe, gate),
        )
    for name, core in DEVICES.items():
        out[name] = (
            {"type": "minecraft:crafting_shaped", "category": "equipment",
             "key": {"I": V("iron_ingot"), "R": V("redstone"), "C": V(core)},
             "pattern": [" R ", "ICI", " R "], "result": {"id": H(name)}},
            _advancement("redstone", name, H(name), V("redstone")),
        )
    for hull, core in VEHICLES.items():
        name = f"{hull}_spawner"
        out[name] = (
            {"type": "minecraft:crafting_shaped", "category": "equipment",
             "key": ({"B": V("iron_block")} if hull in HEAVY else {}) | {"I": V("iron_ingot"), "R": V("redstone"), "C": V(core)},
             "pattern": ["BCB" if hull in HEAVY else "ICI", "CRC", "I I"], "result": {"id": H(name)}},
            _advancement("iron", name, H(name), V("iron_ingot")),
        )
    return out


def main() -> None:
    recipe_dir = DATA / "recipe"
    adv_dir = DATA / "advancement" / "recipes" / "equipment"
    recipe_dir.mkdir(parents=True, exist_ok=True)
    adv_dir.mkdir(parents=True, exist_ok=True)
    outputs = build_outputs()
    for name, (recipe, advancement) in sorted(outputs.items()):
        (recipe_dir / f"{name}.json").write_text(
            json.dumps(recipe, indent=2) + "\n", encoding="utf-8")
        (adv_dir / f"{name}.json").write_text(
            json.dumps(advancement, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {len(outputs)} recipes + {len(outputs)} advancements under {DATA}")


if __name__ == "__main__":
    main()
