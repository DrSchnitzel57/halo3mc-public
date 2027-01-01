"""What the air of a place sounds like: Halo's echoes, and the wind, birds and machines of every level.

``air.json`` holds every echo by name (loudness in decibels, times in seconds), what is heard with water over one's ears,
and for each level the places its designers named: which echo, which sound that goes on, and how fast one turns into the
other.
"""

from __future__ import annotations

import base64
import json
import zlib
from pathlib import Path
from typing import Any

import numpy as np

from . import files, masonry, space
from .archive import H3EKArchive
from .tagfile import TagFile

_ECHO = {"room": "room intensity", "room_high": "room intensity hf", "decay": "decay time (.1 to 20)", "decay_high": "decay hf ratio (.1 to 2)",
         "first": "reflections intensity", "first_after": "reflections delay (0 to .3)", "rest": "reverb intensity",
         "rest_after": "reverb delay (0 to .1)", "diffusion": "diffusion", "density": "density", "high": "hf reference(20 to 20,000)"}
WATER = "tags/sound/default.sound_global_propagation"


def _name(ref: Any) -> str:
    return ref.path.rpartition("/")[2] if ref else ""


def _path(ref: Any) -> str:
    return ref.path if ref else ""


def table(kit: H3EKArchive) -> tuple[dict[str, Any], set[str]]:
    """The whole table, and the sounds that go on in it."""
    echoes: dict[str, Any] = {}
    rows = [n for n in sorted(kit.entries) if n.endswith(".sound_environment")]
    for name, file in kit.extract(rows).items():
        root = TagFile(file.read_bytes()).root
        echoes[name.rpartition("/")[2].partition(".")[0]] = {k: round(root[v], 4) for k, v in _ECHO.items()}
    beds: set[str] = set()
    levels: dict[str, Any] = {}
    maps = [n for n in sorted(kit.entries) if n.endswith(".scenario") and n.startswith(("tags/levels/solo/", "tags/levels/multi/", "tags/levels/dlc/"))
            and "/s3d_" not in n]
    for name, file in kit.extract(maps).items():
        places: dict[str, Any] = {}
        for row in TagFile(file.read_bytes()).root["acoustics palette"]:
            echo, air = row["reverb"], row["ambience"]
            place = {"echo": _name(echo["sound environment"]), "echo_fade": round(echo["interpolation time"], 3), "bed": _path(air["background sound"]),
                     "more": _path(air["inside cluster sound"]), "fade": round(air["interpolation time"], 3)}
            for scale in ("interior", "portal", "exterior"):
                place[scale] = round(air[scale + " scale"], 3)
            places[row["name"]] = {k: v for k, v in place.items() if v}
            beds |= {place["bed"], place["more"]}
        if places:
            levels[name.rpartition("/")[2].partition(".")[0]] = places
    root = TagFile(kit.read(WATER)).root["underwater propagation"]
    water = {"echo": _name(root["sound environment"]), "bed": _path(root["background sound"]), "in": _path(root["entry sound"]),
             "out": _path(root["exit sound"]), "gain": round(root["background sound gain"], 2), "back": round(root["environment ducking"], 2)}
    beds.add(water["bed"])
    return {"echoes": echoes, "water": water, "levels": levels}, beds - {""}


def write(kit: H3EKArchive, out: Path) -> list[tuple[str, str]]:
    """Writes ``air.json`` and names every sound it asks for."""
    text, beds = table(kit)
    out.mkdir(parents=True, exist_ok=True)
    files.put(out / "air.json", json.dumps(text, separators=(",", ":")))
    return [("sound_looping", b) for b in sorted(beds)] + [("sound", text["water"][k]) for k in ("in", "out") if text["water"][k]]


# ---------------------------------------------------------------------- a level one can walk in

#: Blocks a cell of the table of places is wide.
CELL = 2


def _leaves(points: np.ndarray, planes: np.ndarray, nodes: np.ndarray) -> np.ndarray:
    """Which leaf of the level's tree each point is in, -1 for what is solid."""
    plane, back, front = nodes & 0xFFFF, nodes >> 16 & 0xFFFFFF, nodes >> 40 & 0xFFFFFF
    out = np.full(len(points), -1, np.int64)
    who, at = np.arange(len(points)), np.zeros(len(points), np.int64)
    while len(who):
        p = planes[plane[at] & 0x7FFF]
        to = np.where(np.einsum("ij,ij->i", points[who], p[:, :3]) >= p[:, 3], front[at], back[at])
        leaf = (to & 0x800000 != 0) & (to != 0xFFFFFF)
        out[who[leaf]] = to[leaf] & 0x7FFFFF
        going = to & 0x800000 == 0
        who, at = who[going], to[going]
    return out


def places(scenario, root, shift: np.ndarray, low: np.ndarray, size: np.ndarray, section: int = 0, cell: int = CELL) -> dict[str, Any] | None:
    """Which of the level's named airs is where in one of its sections: ``names``, and one byte per cell, 0 for none, by height, then z, then x."""
    names = [row["name"] for row in scenario["acoustics palette"]]
    rows = scenario["scenario cluster data"][section]["acoustics"] if len(scenario["scenario cluster data"]) else ()
    if not names or not len(rows):
        return None
    raw = root["resource interface"]["raw_resources"][0]["raw_items"]
    bsp = (raw["collision bsp"] if len(raw["collision bsp"]) else raw["large collision bsp"])[0]
    planes = np.array([p["plane"] for p in bsp["planes"]], float).reshape(-1, 4)
    nodes = masonry.forks(bsp["bsp3d nodes"])
    # The level has been cut up anew since: what belongs together has the same middle, not the same number.
    boxes = [[c[f"bounds {a}"] for a in "xyz"] for c in root["clusters"]]
    middles = np.array([[(b[0] + b[1]) / 2 for b in box] for box in boxes])
    known = np.array([list(r["centroid"])[:3] for r in scenario["scenario cluster data"][section]["cluster centroids"]], float)
    if not len(known):
        return None
    types = np.array([r["type"] for r in rows], np.int64)
    of = np.full(len(boxes), -1, np.int64)
    endless = [i for i in range(min(len(known), len(types))) if abs(known[i]).max() > 1e30]
    for i, middle in enumerate(middles):
        if np.abs(middle).max() > 1e30:
            of[i] = types[endless.pop(0)] if endless else -1
            continue
        off = np.abs(known - middle).max(1)
        if off.min() < 0.3 and off.argmin() < len(types):
            of[i] = types[off.argmin()]
    leaves = root["leaves"].array()
    leaves = np.asarray(leaves[leaves.dtype.names[0]] if leaves.dtype.names else leaves).astype(np.int64).reshape(-1)
    cells = -(-size // cell)
    y, z, x = np.meshgrid(*(np.arange(cells[a]) for a in (1, 2, 0)), indexing="ij")
    corner = np.stack([x, y, z], -1).reshape(-1, 3) * cell + low
    votes, open_ = np.zeros((len(corner), len(names) + 1), np.uint8), np.zeros(len(corner), bool)
    for off in ((0.5, 0.3, 0.5), (0.2, 0.7, 0.2), (0.8, 0.7, 0.8), (0.2, 0.7, 0.8), (0.8, 0.7, 0.2)):
        leaf = _leaves(space.unpoints(corner + np.array(off) * cell - shift), planes, nodes)
        cluster = np.where((leaf >= 0) & (leaf < len(leaves)), leaves[leaf.clip(0, len(leaves) - 1)], -1)
        name = np.where((cluster >= 0) & (cluster < len(of)), of[cluster.clip(0, len(of) - 1)], -1)
        named = (name >= 0) & (name < len(names))
        votes[np.arange(len(corner)), np.where(named, name + 1, 0)] += 1
        open_ |= (leaf >= 0) & ~named
    votes[:, 0] = votes[:, 0] == 5
    # What nobody named is like most of the rest.
    common = np.bincount(votes.argmax(1), minlength=len(names) + 1)[1:].argmax() + 1
    votes[open_ & (votes[:, 1:].max(1) == 0), common] = 1
    votes[:, 0] &= votes[:, 1:].max(1) == 0
    which = votes.argmax(1).astype(np.uint8).reshape(cells[1], cells[2], cells[0])
    # What is said to be solid borders on what is not: it goes with its neighbours, a few cells deep.
    for _ in range(3):
        for axis in range(3):
            for way in (1, -1):
                to, frm = [slice(None)] * 3, [slice(None)] * 3
                to[axis], frm[axis] = (slice(1, None), slice(None, -1)) if way == 1 else (slice(None, -1), slice(1, None))
                here = which[tuple(to)]
                which[tuple(to)] = np.where(here == 0, which[tuple(frm)], here)
    return {"names": names, "low": low.tolist(), "cells": cells.tolist(), "cell": cell,
            "which": base64.b64encode(zlib.compress(which.tobytes(), 9)).decode()}


def noises(kit: H3EKArchive, scenario, shift: np.ndarray) -> list[list[Any]]:
    """What is heard at some places of a level all the time: the loop, where, how far off it is still whole and how far it carries."""
    out = []
    refs = [row[next(iter(row.keys()))] for row in scenario["sound scenery palette"]]
    loops = {r.path: [a["type"].path for a in TagFile(kit.read(f"tags/{r.path}.sound_scenery")).root["object"]["attachments"]
                      if a["type"] and a["type"].group == "lsnd"] for r in refs if r and f"tags/{r.path}.sound_scenery" in kit.entries}
    for row in scenario["sound scenery"]:
        ref = refs[row["type"]] if 0 <= row["type"] < len(refs) else None
        if not ref or ref.path not in loops:
            continue
        at = space.points(row["object data"]["position"])[0] + shift
        near, far = (v * space.WU_TO_BLOCKS for v in row["sound_scenery"]["override distance bounds"])
        out += [[path, *(round(float(v), 2) for v in at), round(near, 2), round(far, 2)] for path in loops[ref.path]]
    return out
