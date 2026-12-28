#!/usr/bin/env python3
"""Everything Minecraft wants to be told about the Halo blocks in files: their names, what they look like without the
player's own Halo files, which tool breaks them and how they are made. Run it after changing ``halo_blocks.json``."""
import json
from pathlib import Path

RES = Path(__file__).resolve().parents[1] / "fabric/src/main/resources"
BLOCKS = json.loads((RES / "halo_blocks.json").read_text(encoding="utf-8"))
PLAIN = {"metal": "iron_block", "grate": "iron_block", "concrete": "gray_concrete", "wood": "spruce_planks", "grass": "moss_block", "sand": "sand", "stone": "stone", "flesh": "nether_wart_block"}
TOOL = {"wood": "axe", "grass": "shovel", "sand": "shovel", "flesh": "hoe"}
SHAPES = {"slab": "Slab", "stairs": "Stairs", "slope": "Slope", "low_slope": "Low Slope", "high_slope": "High Slope", "corner": "Slope Corner",
          "inner_corner": "Inner Slope Corner", "wall": "Panel", "thick_wall": "Thick Panel", "wedge": "Wedge", "curve": "Curve", "curve_end": "Curve End",
          "post": "Post", "beam": "Beam"}
#: What cannot be cut from anything else: the block, how many, the grid, what lies in it, and what tells a player about it.
MADE = [
    ("forerunner_metal", 16, ["SIS", "IQI", "SIS"], {"S": "minecraft:stone", "I": "minecraft:iron_ingot", "Q": "minecraft:quartz"}, "minecraft:quartz"),
    ("unsc_metal_wall", 16, ["SIS", "ICI", "SIS"], {"S": "minecraft:stone", "I": "minecraft:iron_ingot", "C": "minecraft:coal"}, "minecraft:iron_ingot"),
    ("steel_beam", 16, ["CIC", "III", "CIC"], {"C": "minecraft:cobblestone", "I": "minecraft:iron_ingot"}, "minecraft:iron_ingot"),
    ("red_steel", 8, ["BBB", "BDB", "BBB"], {"B": "halo3mc:steel_beam", "D": "minecraft:red_dye"}, "halo3mc:steel_beam"),
    ("rusty_steel", 8, ["BBB", "BDB", "BBB"], {"B": "halo3mc:steel_beam", "D": "minecraft:water_bucket"}, "halo3mc:steel_beam"),
    ("ancient_bark", 8, ["LLL", "LML", "LLL"], {"L": "#minecraft:logs", "M": "minecraft:moss_block"}, "minecraft:moss_block"),
    ("unsc_wood_panel", 8, ["PPP", "PNP", "PPP"], {"P": "#minecraft:planks", "N": "minecraft:iron_nugget"}, "minecraft:iron_nugget"),
    ("valley_grass", 8, ["GGG", "GBG", "GGG"], {"G": "minecraft:grass_block", "B": "minecraft:bone_meal"}, "minecraft:grass_block"),
    ("coastal_sand", 8, ["SSS", "SCS", "SSS"], {"S": "minecraft:sand", "C": "minecraft:clay_ball"}, "minecraft:clay_ball"),
    ("flood_flesh", 8, ["RRR", "RSR", "RRR"], {"R": "minecraft:rotten_flesh", "S": "minecraft:slime_ball"}, "minecraft:rotten_flesh"),
    ("flood_growth", 8, ["FFF", "FBF", "FFF"], {"F": "halo3mc:flood_flesh", "B": "minecraft:bone_meal"}, "halo3mc:flood_flesh"),
]
FORERUNNER = [b["name"] for b in BLOCKS if b["name"].startswith("forerunner_")]
#: What a stonecutter makes: from each of these, each of those.
CUT = [(["forerunner_metal"], [n for n in FORERUNNER if n != "forerunner_metal"]),
       (["unsc_metal_wall"], ["unsc_floor", "unsc_grate", "unsc_boilerplate", "unsc_ramp"]),
       (["steel_beam"], ["factory_panel", "floor_plate"]),
       (["minecraft:gray_concrete"], ["unsc_concrete", "unsc_concrete_sections"]),
       (["minecraft:light_gray_concrete"], ["coastal_concrete"]), (["minecraft:white_concrete"], ["coastal_plaster"]),
       (["minecraft:stone", "minecraft:andesite"], ["valley_rock"])]


def put(path: str, what) -> None:
    to = RES / path
    to.parent.mkdir(parents=True, exist_ok=True)
    to.write_text(json.dumps(what, indent=2) + "\n", encoding="utf-8")


def known(name: str, recipe: str, thing: str) -> None:
    put(f"data/halo3mc/advancement/recipes/blocks/{name}.json", {
        "parent": "minecraft:recipes/root",
        "criteria": {"has_the_recipe": {"conditions": {"recipes": recipe}, "trigger": "minecraft:recipe_unlocked"},
                     "has_it": {"conditions": {"items": [{"items": thing}]}, "trigger": "minecraft:inventory_changed"}},
        "requirements": [["has_the_recipe", "has_it"]], "rewards": {"recipes": [recipe]}})


def block_models() -> None:
    for b in BLOCKS:
        name, stuff = b["name"], b["stuff"]
        path = RES / f"assets/halo3mc/blockstates/{name}.json"
        state = {"variants": {"": {"model": f"halo3mc:block/halo_{stuff}"}}}
        path.write_text(json.dumps(state), encoding="utf-8")
    particles = PLAIN | {"concrete": "smooth_stone", "grass": "dirt", "grate": "copper_grate"}
    for stuff in {b["stuff"] for b in BLOCKS}:
        path = RES / f"assets/halo3mc/models/block/halo_{stuff}.json"
        model = {"textures": {"particle": "minecraft:block/" + particles[stuff]}}
        path.write_text(json.dumps(model), encoding="utf-8")


def main() -> None:
    block_models()
    lang = json.loads((RES / "assets/halo3mc/lang/en_us.json").read_text(encoding="utf-8"))
    tags: dict[str, list[str]] = {}
    for b in BLOCKS:
        name = b["name"]
        lang[f"block.halo3mc.{name}"] = b["title"]
        put(f"assets/halo3mc/items/{name}.json", {"model": {"type": "minecraft:model", "model": f"halo3mc:item/{name}"}})
        put(f"assets/halo3mc/models/item/{name}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"minecraft:block/{PLAIN[b['stuff']]}"}})
        tags.setdefault("mineable/" + TOOL.get(b["stuff"], "pickaxe"), []).append(f"halo3mc:{name}")
    tags["supports_vegetation"] = [f"halo3mc:{b['name']}" for b in BLOCKS if b["stuff"] == "grass"]
    for tag, all_ in tags.items():
        put(f"data/minecraft/tags/block/{tag}.json", {"values": all_})
    for shape, title in SHAPES.items():
        lang[f"shape.halo3mc.{shape}"] = title
    lang["shape.halo3mc.turn"] = "%s to change its shape"
    lang["itemGroup.halo3mc.blocks"] = "Halo 3 Blocks"
    put("assets/halo3mc/lang/en_us.json", lang)
    for name, count, grid, key, told in MADE:
        put(f"data/halo3mc/recipe/blocks/{name}.json", {"type": "minecraft:crafting_shaped", "category": "building", "key": key, "pattern": grid,
                                                         "result": {"count": count, "id": f"halo3mc:{name}"}})
        known(name, f"halo3mc:blocks/{name}", told)
    for sources, results in CUT:
        for source in sources:
            thing = source if ":" in source else f"halo3mc:{source}"
            for name in results:
                recipe = f"{name}_from_{source.split(':')[-1]}"
                put(f"data/halo3mc/recipe/blocks/{recipe}.json", {"type": "minecraft:stonecutting", "ingredient": thing, "result": {"count": 1, "id": f"halo3mc:{name}"}})
                known(recipe, f"halo3mc:blocks/{recipe}", thing)
    made = {m[0] for m in MADE} | {r for _, rs in CUT for r in rs}
    missing = [b["name"] for b in BLOCKS if b["name"] not in made]
    assert not missing, f"nothing makes {missing}"


if __name__ == "__main__":
    main()
