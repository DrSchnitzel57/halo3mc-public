#!/usr/bin/env python3
"""Collision scan: no 26.3 VANILLA recipe may match a halo3mc fixture grid (and vice versa).

Why: the crafting result slot picks the FIRST recipe that matches a grid. Our live cells
place ingredient grids by hand, so a grid that also completes a vanilla recipe (e.g. the
classic copper-over-copper-over-stick column is exactly the sword pattern, which is how
candidate run 1's "magnum" became a copper_sword) makes the craft ambiguous. This scans
every vanilla shaped/shapeless recipe from the merged 26.3 jar against every generated
grid, mirroring ShapedRecipePattern.matches (equal trimmed dimensions, equal ingredient
count, per-cell ingredient containment) and vanilla shapeless multiset matching.

Usage (jar path overridable):

    python3 tools/survival_recipes_scan.py [path/to/minecraft-merged.jar]

Exits nonzero on any collision. Run after changing any pattern in survival_recipes.py.
"""

from __future__ import annotations

import glob
import json
import os
import sys
import zipfile

DEFAULT_JAR = os.path.expanduser(
    "~/.gradle/caches/fabric-loom/26.3/minecraft-merged.jar")
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def fq(i: str) -> str:
    return i if ":" in i else "minecraft:" + i


def load_tags(z: zipfile.ZipFile) -> dict[str, set[str]]:
    tags: dict[str, set[str]] = {}
    for n in z.namelist():
        if n.startswith("data/minecraft/tags/item/") and n.endswith(".json"):
            d = json.loads(z.read(n))
            vals = set()
            for e in d.get("values", []):
                vals.add(fq(e if isinstance(e, str) else e["id"]))
            tags["#" + fq(n[len("data/minecraft/tags/item/"): -5])] = vals
    return tags


def ing_matches(spec, item: str, tags) -> bool:
    if isinstance(spec, list):
        return any(ing_matches(s, item, tags) for s in spec)
    if isinstance(spec, str):
        if spec.startswith("#"):
            return item in tags.get(spec, set())
        return fq(spec) == item
    if isinstance(spec, dict):
        if "item" in spec:
            return fq(spec["item"]) == item
        if "tag" in spec:
            return item in tags.get(spec["tag"], set())
    return False


def to_grid(recipe: dict):
    key = recipe["key"]
    return [[key.get(c) for c in row] for row in recipe["pattern"]]


def trim(rows):
    rows = [r for r in rows if any(c is not None for c in r)]
    if not rows:
        return None
    keep = [i for i in range(len(rows[0])) if any(r[i] is not None for r in rows)]
    return [[r[i] for i in keep] for r in rows]


def shaped_matches(vanilla: dict, grid, tags) -> bool:
    t = trim(to_grid(vanilla))
    if t is None or len(t) != len(grid):
        return False
    if any(len(a) != len(b) for a, b in zip(t, grid)):
        return False
    for vrow, grow in zip(t, grid):
        for spec, item in zip(vrow, grow):
            if spec is None:
                return False
            if isinstance(spec, dict) and spec.get("count", 1) != 1:
                return False
            if not ing_matches(spec, item, tags):
                return False
    return True


def ingredient_item(spec, tags) -> set[str]:
    if isinstance(spec, str):
        return tags.get(spec, set()) if spec.startswith("#") else {fq(spec)}
    if isinstance(spec, list):
        return set().union(*(ingredient_item(s, tags) for s in spec))
    if isinstance(spec, dict):
        if "item" in spec:
            return {fq(spec["item"])}
        if "tag" in spec:
            return tags.get(spec["tag"], set())
    return set()


def shapeless_matches(vanilla: dict, items: list[str], tags) -> bool:
    v_items = [ingredient_item(s, tags) for s in vanilla["ingredients"]]
    if len(v_items) != len(items):
        return False
    pool = list(v_items)
    for item in items:
        for i, cand in enumerate(pool):
            if item in cand:
                pool.pop(i)
                break
        else:
            return False
    return True


def main() -> int:
    jar = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_JAR
    z = zipfile.ZipFile(jar)
    tags = load_tags(z)
    vanilla_shaped, vanilla_shapeless = {}, {}
    for n in z.namelist():
        if not (n.startswith("data/minecraft/recipe/") and n.endswith(".json")):
            continue
        d = json.loads(z.read(n))
        name = n[len("data/minecraft/recipe/"): -5]
        if d.get("type") == "minecraft:crafting_shaped":
            vanilla_shaped[name] = d
        elif d.get("type") == "minecraft:crafting_shapeless":
            vanilla_shapeless[name] = d

    collisions = []
    for f in sorted(glob.glob(os.path.join(
            ROOT, "fabric/src/main/resources/data/halo3mc/recipe/*.json"))):
        name = os.path.basename(f)[:-5]
        d = json.load(open(f))
        if d["type"] == "minecraft:crafting_shaped":
            grid = to_grid(d)
            for vn, v in vanilla_shaped.items():
                if shaped_matches(v, grid, tags):
                    collisions.append(f"{name} <- vanilla {vn}")
        else:
            items = []
            for spec in d["ingredients"]:
                if isinstance(spec, str):
                    items.append(spec)
                elif isinstance(spec, dict):
                    items.append(fq(spec.get("item", "?")))
            if any(i.startswith("halo3mc:") for i in items):
                continue  # no vanilla recipe consumes our guns
            for vn, v in vanilla_shapeless.items():
                if shapeless_matches(v, items, tags):
                    collisions.append(f"{name} <- vanilla {vn}")
    for c in collisions:
        print("COLLISION:", c)
    print(f"scanned {len(vanilla_shaped)} shaped + {len(vanilla_shapeless)} shapeless"
          f" vanilla recipes: {len(collisions)} collisions")
    return 1 if collisions else 0


if __name__ == "__main__":
    raise SystemExit(main())
