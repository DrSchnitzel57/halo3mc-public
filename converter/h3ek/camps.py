"""Camps, wrecks and gun positions the way Bungie set them up in the campaign, to stand in any world.

``camps.json`` holds, for each, what lies about (kit path, place, turn) and where its people stood. Places are blocks from
the middle; the second number is how high above the ground something is, wherever the ground may be. Halo leans things to
its slopes; here they stand straight, for ground that comes in steps.
"""
from __future__ import annotations

import math
import random
from typing import Any

import numpy as np

from converter.h3ek import levels, maps, space
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.tagfile import TagFile

SOLO = "levels/solo/"
#: What a camp is called -> (level, middle and radius in Halo's units, what of it isn't wanted).
CAMPS: dict[str, tuple[str, tuple[float, float, float], float, tuple[str, ...]]] = {
    "tower_1": ("070_waste/070_waste", (61.9, 360.5, 18.1), 10.0, ()),
    "tower_2": ("070_waste/070_waste", (-119.0, 227.5, 25.9), 11.0, ()),
    "tower_3": ("070_waste/070_waste", (-127.8, 289.8, 20.8), 9.0, ()),
    "tower_4": ("070_waste/070_waste", (-23.6, 229.9, 16.6), 9.0, ()),
    "tower_5": ("030_outskirts/030_outskirts", (-15.7, 132.4, 0.8), 9.0, ()),
    "tower_6": ("030_outskirts/030_outskirts", (13.1, 147.6, -2.5), 9.0, ()),
    "tower_7": ("030_outskirts/030_outskirts", (105.5, -53.4, 0.3), 9.0, ()),
    "tower_8": ("030_outskirts/030_outskirts", (2.4, -193.5, -5.5), 9.0, ()),
    "tower_9": ("030_outskirts/030_outskirts", (-151.0, 259.0, 2.6), 11.0, ()),
    "tower_10": ("100_citadel/100_citadel", (221.0, -79.6, 35.8), 9.0, ()),
    "tower_11": ("100_citadel/100_citadel", (97.7, -38.4, 14.6), 9.0, ()),
    "camp_1": ("070_waste/070_waste", (78.0, 185.0, 21.3), 9.0, ()),
    "camp_2": ("070_waste/070_waste", (74.1, 56.4, -1.4), 9.0, ()),
    "camp_3": ("070_waste/070_waste", (38.2, 87.0, 5.5), 9.0, ()),
    "camp_4": ("070_waste/070_waste", (48.0, 331.4, 23.8), 8.0, ()),
    "camp_5": ("070_waste/070_waste", (-25.9, -68.9, -16.9), 8.0, ()),
    "camp_6": ("100_citadel/100_citadel", (-248.0, 214.0, -10.6), 9.0, ()),
    "gun_1": ("040_voi/040_voi", (-118.7, 63.3, 1.4), 12.0, ()),
    "gun_2": ("070_waste/070_waste", (20.8, 349.7, 16.4), 10.0, ()),
    "nest_1": ("040_voi/040_voi", (-115.0, 27.0, -1.0), 8.0, ()),
    "nest_2": ("040_voi/040_voi", (-49.9, 30.3, -1.2), 8.0, ()),
    "post_1": ("040_voi/040_voi", (-111.36, 26.52, -1.5), 2.95, ()),
    "post_2": ("040_voi/040_voi", (-118.45, 29.2, -0.5), 2.4, ("missle_stand",)),
    "store_1": ("030_outskirts/030_outskirts", (-119.6, 264.9, -0.4), 8.0, ("cov_barrier",)),
    "wreck_1": ("010_jungle/010_jungle", (17.0, 19.8, -6.8), 7.0, ()),
    "wreck_2": ("070_waste/070_waste", (53.1, 280.0, 20.4), 7.0, ()),
    "wreck_3": ("030_outskirts/030_outskirts", (-168.7, 229.0, -1.1), 9.0, ()),
    "wreck_4": ("100_citadel/100_citadel", (-210.0, 207.0, -11.1), 9.0, ()),
    "wreck_5": ("120_halo/120_halo", (-311.0, -366.2, -16.9), 9.0, ("crash_engine_rb", "crash_engine_lb/")),
    "phantom_1": ("070_waste/070_waste", (-60.0, 239.2, 29.8), 8.0, ()),
    "phantom_2": ("030_outskirts/030_outskirts", (70.8, -281.5, -24.9), 8.0, ()),
}
_SHIP, _BONES = "objects/levels/solo/060_floodship/", "objects/levels/shared/flood_cov_bones/bones_"
#: Where the Flood has settled. No level has a spot of it that could stand by itself, so these are put together out of what its ship is full of.
NESTS = {"flood_1": 11, "flood_2": 23, "flood_3": 37}
_MILITARY = "objects/gear/human/military/"
#: What else is set up in a place once it is held.
MORE = tuple(_MILITARY + n for n in ("hu_mil_radio_big/hu_mil_radio_big", "h_ammo_crate_lg/h_ammo_crate_lg", "crate_h_gun_rack_2/crate_h_gun_rack_2",
                                    "generator_light/generator_flood", "antennae_mast/antennae_mast"))
#: What Halo's own Forge shows where a game wants something: marks for whoever makes a map of his own.
MARKS = tuple((f"objects/multi/{n}", "crate") for n in (
    "ctf/ctf_flag_spawn_point", "assault/assault_bomb_spawn_point", "assault/assault_bomb_goal_area", "oddball/oddball_ball_spawn_point", "koth/koth_hill_static",
    "territories/territory_static", "vip/vip_destination_static", "infection/infection_haven_static")) + tuple(
    (f"objects/multi/{n}", "scenery") for n in ("spawning/respawn_point", "slayer/slayer_initial_spawn_point"))
#: What somebody falls out of orbit in.
POD = ("objects/vehicles/insertion_pod/insertion_pod", "vehicle")
#: What is no thing of a camp: marks, sky, plants, helpers.
NOT = ("pathfinding", "invisible", "sky", "skies", "plant_", "bush", "/fx/", "light_glow", "god_ray", "/multi/", "cinematic", "blocker", "tripmine_permanent",
       "teleporter", "_anchor", "crater_shield", "decal", "speaker", "capital_ship", "cruiser", "frigate", "tether_debris", "_door_", "sand_open", "reach_moa",
       "hanglight", "security_", "large_switch", "out_leaves", "forerunner_terminal", "sentinel_", "monitor", "/pelican/pelican", "rocket_launcher_ammo", "mech_break", "fire_large", "/smoke_light")


#: What rises from a wreck, so that it is seen from afar -> how high on it.
BURNS = {"wreck": (("levels/solo/010_jungle/fx/smoke/smoke_thick_large_windy_crash/smoke_thick_large_windy_crash", 1.0),
                   ("fx/scenery_fx/fire/fire_medium/fire_medium", 0.2), ("fx/scenery_fx/fire/fire_small/fire_small", 0.2)),
         "phantom": (("levels/solo/030_outskirts/fx/crashed_phantom/crashed_phantom_smoke", 1.0), ("levels/solo/030_outskirts/fx/crashed_phantom/crashed_phantom_fire", 0.2),
                     ("fx/scenery_fx/fire/fire_small/fire_small", 0.2)),
         "store": (("levels/solo/070_waste/fx/smoke_light_large_windy/smoke_light_large_windy", 0.6), ("fx/scenery_fx/flares/light_flashing/light_flashing_red", 1.6))}
#: What belongs together and stands as one -> what else of it there is, how far off, and whether it stands upright
#: rather than lies as it fell.
WHOLE = {"cov_watchtower_base": (("cov_watchtower_pod",), 12.0, True), "/bfg/": ((), 0.0, True), "crash_hull": (("crash_",), 13.0, False),
         "pelican_crashed_h3": (("crash_",), 9.0, False), "phantom_damaged": (("phd_",), 9.0, False)}


class Ground:
    """The ground of a level, to be asked how high it is."""

    def __init__(self, kit: H3EKArchive, scenario) -> None:
        self.kit, self.scenario, self.shells = kit, scenario, {}

    def _shell(self, name: str) -> tuple[np.ndarray, np.ndarray]:
        if name not in self.shells:
            shell = levels.Shell(self.kit.read(f"tags/{name}.scenario_structure_bsp"))
            corners, at = [], []
            for index, box, matrix, place in shell.pieces():
                found = shell.mesh(index, box) if index >= 0 else None
                if found is not None:
                    v = levels._placed(found[0], matrix, place)["position"].astype(float)
                    corners.append(v[found[1].reshape(-1, 3)])
            self.shells[name] = np.concatenate(corners)
        return self.shells[name]

    def near(self, middle: np.ndarray, wide: float) -> np.ndarray:
        """The triangles about a place, in blocks."""
        out = []
        for row in self.scenario["structure bsps"]:
            ref = row["structure bsp"]
            if not ref or f"tags/{ref.path}.scenario_structure_bsp" not in self.kit.entries:
                continue
            t = self._shell(ref.path)
            low, high = t.min(1), t.max(1)
            hit = ((low[:, (0, 2)] < middle[[0, 2]] + wide) & (high[:, (0, 2)] > middle[[0, 2]] - wide)).all(1) & (low[:, 1] < middle[1] + 20) & (high[:, 1] > middle[1] - 20)
            out.append(t[hit])
        return np.concatenate(out) if out else np.zeros((0, 3, 3))


def under(ground: np.ndarray, at: np.ndarray) -> tuple[float, np.ndarray] | None:
    """How high the ground right below a place is, and which way it faces."""
    a, b, c = ground[:, 0], ground[:, 1], ground[:, 2]
    e, f, p = (b - a)[:, (0, 2)], (c - a)[:, (0, 2)], at[[0, 2]] - a[:, (0, 2)]
    area = e[:, 0] * f[:, 1] - e[:, 1] * f[:, 0]
    good = np.abs(area) > 1e-9
    u = np.where(good, (p[:, 0] * f[:, 1] - p[:, 1] * f[:, 0]) / np.where(good, area, 1), -1)
    v = np.where(good, (e[:, 0] * p[:, 1] - e[:, 1] * p[:, 0]) / np.where(good, area, 1), -1)
    hit = good & (u >= -1e-6) & (v >= -1e-6) & (u + v <= 1 + 1e-6)
    high = a[:, 1] + u * (b - a)[:, 1] + v * (c - a)[:, 1]
    hit &= high < at[1] + 0.6
    if not hit.any():
        return None
    best = np.where(hit, high, -1e9).argmax()
    n = np.cross(b[best] - a[best], c[best] - a[best])
    n /= np.linalg.norm(n)
    return float(high[best]), n * (1 if n[1] >= 0 else -1)


def slope(ground: np.ndarray, at: np.ndarray, wide: float) -> tuple[float, np.ndarray] | None:
    """How high the ground lies under something of some size, and which way it slopes, bumps left out."""
    spots = []
    for x in (-1, -0.5, 0, 0.5, 1):
        for z in (-1, -0.5, 0, 0.5, 1):
            found = under(ground, at + (x * wide, 0.3 * wide, z * wide))
            if found and abs(found[0] - at[1]) < 2 + 0.7 * wide:
                spots.append((x * wide, z * wide, found[0]))
    if len(spots) < 6:
        return under(ground, at)
    p = np.array(spots)
    keep = np.ones(len(p), bool)
    for _ in range(3):
        a, b, c = np.linalg.lstsq(np.c_[p[keep][:, :2], np.ones(keep.sum())], p[keep][:, 2], rcond=None)[0]
        off = np.abs(p[:, 0] * a + p[:, 1] * b + c - p[:, 2])
        keep = off <= max(0.3, np.median(off) * 2.0)
    n = np.array((-a, 1.0, -b))
    return float(c), n / np.linalg.norm(n)


def _upright(n: np.ndarray) -> np.ndarray:
    """The turn that makes a slope level."""
    axis = np.cross(n, (0.0, 1.0, 0.0))
    s, c = np.linalg.norm(axis), n[1]
    if s < 1e-6:
        return np.eye(3)
    x, y, z = axis / s
    k = np.array([[0, -z, y], [z, 0, -x], [-y, x, 0]])
    return np.eye(3) + s * k + (1 - c) * k @ k


def _level(m: np.ndarray) -> np.ndarray:
    """The same turn with nothing but the way it looks left of it."""
    ahead = -m[:, 2]
    yaw = math.atan2(-ahead[0], -ahead[2])
    return np.array([[math.cos(yaw), 0, math.sin(yaw)], [0, 1, 0], [-math.sin(yaw), 0, math.cos(yaw)]])


def _matrix(q) -> np.ndarray:
    return space.quat_matrix(q)


def _turn(m: np.ndarray) -> list[float]:
    """Such a matrix, which is in the game's axes already, as x, y, z, w."""
    x, y, z, w = levels.quaternion(m)  # this one takes it for one of Halo's and turns it over
    return [round(v, 5) for v in (-z, -x, y, w)]


def build(kit: H3EKArchive) -> dict[str, Any]:
    out: dict[str, Any] = {}
    known: dict[str, tuple] = {}
    for name, (level, middle, wide, without) in CAMPS.items():
        if level not in known:
            root = TagFile(kit.read(f"tags/{SOLO}{level}.scenario")).root
            known = {level: (root, maps.things(kit, root, np.zeros(3)), Ground(kit, root))}
        root, placed, land = known[level]
        centre, reach = space.points(middle)[0], wide * space.WU_TO_BLOCKS
        ground = land.near(centre, reach + 8)
        base = under(ground, centre + (0, 1, 0))
        floor = base[0] if base else centre[1]

        def stand(at: np.ndarray) -> tuple[list[float], np.ndarray]:
            low = under(ground, at)
            up = at[1] - (low[0] if low else floor)
            return [round(float(v), 3) for v in (at[0] - centre[0], up, at[2] - centre[2])], _upright(low[1]) if low and low[1][1] > 0.6 else np.eye(3)

        def inside(at: np.ndarray) -> bool:
            return math.hypot(at[0] - centre[0], at[2] - centre[2]) <= reach and abs(at[1] - centre[1]) < 14

        near = [t for t in placed if inside(np.array(t["at"])) and not any(w in t["what"] for w in (*NOT, *without))]
        wholes = []
        for t in near:
            for what, (parts, far, upright) in WHOLE.items():
                if what in t["what"]:
                    at, stood = np.array(t["at"]), _matrix(t["turn"])
                    low = slope(ground, at, 4.0 if upright else 9.0) or (at[1], np.array((0.0, 1.0, 0.0)))
                    wholes.append((t, at, parts, far, (_level(stood) @ stood.T) if upright else np.eye(3), 0.0 if upright else at[1] - low[0]))
        things = []
        for t in near:
            at, stood = np.array(t["at"]), _matrix(t["turn"])
            where, level_out = stand(at)
            for first, foot, parts, far, turned, up in wholes:
                if t is first or any(p in t["what"] for p in parts) and np.linalg.norm(at - foot) < far:
                    off = turned @ (at - foot)
                    where, level_out = [round(float(v), 3) for v in (foot[0] - centre[0] + off[0], up + off[1], foot[2] - centre[2] + off[2])], turned
            one = {"what": t["what"], "kind": t["kind"], "at": where, "turn": _turn(level_out @ stood)}
            if "variant" in t:
                one["variant"] = t["variant"]
            things.append(one)
        people = []
        names = [maps._ref(row) for row in root["character palette"]]
        guns = [maps._ref(row) for row in root["weapon palette"]]
        for squad in root["squads"]:
            for team in squad["fire-teams"]:
                for spot in team["starting locations"]:
                    at = space.points(spot["position"])[0]
                    if not inside(at):
                        continue
                    who = spot["character type"] if spot["character type"] >= 0 else team["character type"]
                    gun = spot["initial weapon"] if spot["initial weapon"] >= 0 else team["initial weapon"]
                    if not 0 <= who < len(names) or names[who] is None:
                        continue
                    where, _ = stand(at)
                    ahead = space.vectors([math.cos(spot["facing (yaw, pitch)"][0]), math.sin(spot["facing (yaw, pitch)"][0]), 0.0])[0]
                    one = {"who": names[who].path.rpartition("/")[2], "at": where, "yaw": round(math.degrees(math.atan2(-ahead[0], ahead[2])), 1), "squad": squad["name"]}
                    if 0 <= gun < len(guns) and guns[gun] is not None:
                        one["gun"] = guns[gun].path.rpartition("/")[2]
                    people.append(one)
        hull = next((t["at"] for t in things if any(h in t["what"] for h in ("crash_hull", "pelican_crashed_h3/", "phantom_damaged/phantom_damaged", "resupply_capsule_fired"))), None)
        for i, (what, up) in enumerate(BURNS.get(name.partition("_")[0], ()) if hull else ()):
            things.append({"what": what, "kind": "effect scenery", "at": [round(hull[0] + (0.0, 3.4, -2.6)[i], 3), up, round(hull[2] + (0.0, -2.8, 3.1)[i], 3)], "turn": [0, 0, 0, 1]})
        if name.startswith("store"):  # they came down into a hole of their own
            things = [t if "/fx/" in t["what"] or t["what"].startswith("fx/") else t | {"at": [t["at"][0], round(t["at"][1] + 0.45, 3), t["at"][2]]} for t in things]
        out[name] = {"level": level.rpartition("/")[2], "wide": round(reach, 1), "stands": True, "things": things, "people": people}
    return out


def nests() -> dict[str, Any]:
    return {name: nest(seed) for name, seed in NESTS.items()}


def nest(seed: int) -> dict[str, Any]:
    """A heap in the middle, sacks all around that burst when somebody comes near, and what is left of whoever was there."""
    chance, things, people = random.Random(seed), [], []

    def put(what: str, kind: str, near: float, far: float, up: float = 0.0, apart: float = 0.0, lies: bool = False) -> None:
        for _ in range(60):
            a, r = chance.uniform(0, math.tau), chance.uniform(near, far)
            x, z = math.cos(a) * r, math.sin(a) * r
            if all(math.hypot(x - t["at"][0], z - t["at"][2]) > max(apart, t["room"]) for t in things):
                break
        else:
            return
        turn = levels.turn(chance.uniform(0, math.tau), chance.uniform(-0.3, 0.3) if lies else 0.0, chance.uniform(-0.4, 0.4) if lies else 0.0)
        things.append({"what": what, "kind": kind, "at": [round(x, 3), up, round(z, 3)], "turn": [round(v, 5) for v in levels.quaternion(turn)], "room": apart})

    put(_SHIP + "flood_blockage/flood_blockage", "scenery", 0.0, 0.1, 1.0, 5.0)
    for _ in range(2):
        put("objects/levels/shared/flood_mound/flood_mound", "scenery", 8.0, 12.0, 0.6, 5.5)
    for _ in range(11):
        put(_SHIP + "floodball_pulsing/floodball_pulsing", "scenery", 5.0, 16.0, 0.7, 3.8)
    for part in ("ribs", "skull_elite", "leg_large", "skull_grunt_broken", "ribs_small", "leg_small", "generic_plate", "skull_elite_broken", "leg_large", "ribs"):
        put(_BONES + f"{part}/bones_{part}", "crates", 3.0, 15.0, 0.12, 0.6, True)
    for what, kind in (("objects/weapons/rifle/shotgun/shotgun", "weapons"), ("objects/weapons/turret/flamethrower/flamethrower", "weapons"),
                       ("objects/weapons/grenade/firebomb_grenade/firebomb_grenade", "equipment"), ("objects/weapons/grenade/firebomb_grenade/firebomb_grenade", "equipment")):
        put(what, kind, 5.0, 13.0, 0.15, 0.8)
    for t in things:
        del t["room"]
    for who in ("floodcombat_human", "floodcombat_elite", "flood_carrier", "floodcombat_human", "floodcombat_brute", "flood_infection", "flood_infection", "flood_carrier",
                "floodcombat_human", "flood_infection", "flood_infection", "flood_pureform_ranged"):
        a, r = chance.uniform(0, math.tau), chance.uniform(6.0, 15.0)
        people.append({"who": who, "at": [round(math.cos(a) * r, 3), 0.0, round(math.sin(a) * r, 3)], "yaw": round(chance.uniform(-180, 180), 1), "squad": "nest"})
    return {"level": "110_hc", "wide": 17.0, "things": things, "people": people}


def entries(camps: dict[str, Any]) -> dict[str, tuple[str, str, str]]:
    """What stands in them, for ``library.describe``."""
    return {f"map:{t['what']}": (t["what"], maps.KINDS[t["kind"]], "") for camp in camps.values() for t in camp["things"]} | {
        f"map:{n}": (n, kind, "") for n, kind in (*((m, "crate") for m in MORE), *MARKS, POD)}


if __name__ == "__main__":
    import collections
    import json
    import sys

    camps = build(H3EKArchive(sys.argv[1], sys.argv[2])) | nests()
    for name, camp in camps.items():
        print(name, camp["level"], dict(collections.Counter(t["what"].rpartition("/")[2] for t in camp["things"])), dict(collections.Counter(p["who"] for p in camp["people"])))
    json.dump(camps, open(sys.argv[3], "w"))
