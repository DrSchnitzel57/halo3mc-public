"""A campaign level as one long place to play along: many maps' worth of ``maps.py``, put together.

A level is made of sections, Halo's own, of which it has a few in memory at a time. Each is cut into parts no larger
than a multiplayer map. All of them share one set of coordinates and one ground:

* ``maps/<level>.json``    what the level is like, its sections and parts, and what stands about in it
* ``maps/<level>/mission.json``  what happens in it (``missions.py``)
* ``maps/<level>.ground``  what can be walked on, all of it (``grounds.py``)
* ``maps/<level>/<section>.look``         the section as Bungie made it, its water and its light maps
* ``maps/<level>/<section>.mirror``       what its metal mirrors
* ``maps/<level>/<section>_<n>.look``     what is seen of the blocks of a part, ``.green`` what grows on them,
  ``.light`` the light in between
"""
from __future__ import annotations

import base64
import json
import os
import re
import struct
import time
import zlib
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Any

import numpy as np

from converter.h3ek import air, files, greenery, grounds, maps, marks, masonry, mirrors, missions, packed, space
from converter.h3ek.grounds import OPEN
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.tagfile import TagFile

#: Where people can walk is looked at in squares of so many blocks; parts are made of whole ones.
SQUARE = 32
#: A part is no longer than so many squares.
LONGEST = 8
#: Nor does it have more blocks than that.
MOST = 16_000_000
#: Blocks around a part that are worked out along with it, so that nothing shows where two meet.
RIM = 10
#: So far below and above where people walk there are blocks.
BELOW, ABOVE = 16, 42
#: The light for moving things is kept for every so many blocks: these levels are too large for more.
STRIDE = 4
#: Which section a place belongs to is kept for cubes of so many blocks.
CUBE = 8


class Section:
    """One of the pieces Bungie cut a level into."""

    def __init__(self, kit: H3EKArchive, path: str, scenario, number: int) -> None:
        self.number = number
        self.row = scenario["structure bsps"][number]
        self.name = self.row["structure bsp"].path.rpartition("/")[2]
        points = np.array([list(v["point"])[:3] for v in scenario["ai pathfinding data"][number]["vertices"]], float).reshape(-1, 3)
        #: Where creatures can walk, before the level is moved.
        self.walks = _together(space.points(points[np.abs(points).max(1) > 0.5]))
        self.kit, self.path, self.scenario = kit, path, scenario

    def level(self) -> maps.Level:
        return maps.Level(self.kit, self.path, self.number, self.scenario)


def _together(walks: np.ndarray, least: int = 4) -> np.ndarray:
    """Without the few points Bungie's tools left lying far from everything else."""
    if not len(walks):
        return walks
    cube = np.floor(walks / SQUARE).astype(int)
    cube -= cube.min(0) - 1
    count = np.zeros(cube.max(0) + 2, int)
    np.add.at(count, tuple(cube.T), 1)
    near = sum(np.roll(count, move, (0, 1, 2)) for move in np.ndindex(3, 3, 3) for move in [np.subtract(move, 1)])
    return walks[near[tuple(cube.T)] >= least]


def parts(walks: np.ndarray) -> list[tuple[np.ndarray, np.ndarray]]:
    """Boxes over everything that can be walked on, and a little around it."""
    square, count = np.unique(np.floor(walks[:, [0, 2]] / SQUARE).astype(int), axis=0, return_counts=True)
    square = square[count > 1]
    if not len(square):
        return []
    around = np.array([(x, z) for x in (-1, 0, 1) for z in (-1, 0, 1)])
    square = np.unique((square[:, None] + around[None]).reshape(-1, 2), axis=0)
    out = []

    def cut(some: np.ndarray) -> None:
        low, high = some.min(0), some.max(0) + 1
        axis = int((high - low).argmax())
        # An empty row is a better place to cut than the middle.
        rows = np.bincount(some[:, axis] - low[axis], minlength=(high - low)[axis])
        if (high - low)[axis] > LONGEST or (rows == 0).any():
            at = np.arange(1, len(rows))
            cost = rows[1:] + rows[:-1] + np.abs(at - len(rows) / 2) * 0.5
            # Never a thin slice, unless it lies on its own.
            cost[(np.minimum(at, len(rows) - at) < 3) & (rows[1:] > 0) & (rows[:-1] > 0)] += 1000
            line = low[axis] + int(at[cost.argmin()])
            cut(some[some[:, axis] < line])
            cut(some[some[:, axis] >= line])
            return
        box = np.array([low * SQUARE, high * SQUARE])
        near = walks[((walks[:, [0, 2]] >= box[0]) & (walks[:, [0, 2]] < box[1])).all(1)]
        if len(near):
            floor, top = np.floor(near[:, 1].min()) - BELOW, np.ceil(near[:, 1].max()) + ABOVE
            if (high - low).prod() * SQUARE * SQUARE * (top - floor) > MOST and (high - low)[axis] >= 6:
                line = low[axis] + (high - low)[axis] // 2
                cut(some[some[:, axis] < line])
                cut(some[some[:, axis] >= line])
                return
            out.append((np.array([box[0][0], floor, box[0][1]]), np.array([box[1][0], top, box[1][1]])))

    cut(square)
    return out


def _glow(build: masonry.Masonry, pages: np.ndarray) -> bytes:
    glow = build.light(pages, STRIDE).astype("<f2")
    header = {"low": build.low.tolist(), "size": [glow.shape[2], glow.shape[0], glow.shape[1]], "step": STRIDE}
    text = json.dumps(header, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    return b"HLT2" + struct.pack("<I", len(text)) + text + packed.rows(packed.coarse(glow.reshape(-1, 16).view("<u2"), 3))


def settled(sections: list[Section], shift: np.ndarray) -> np.ndarray:
    """One small move for all of them, so that most of their floors and walls lie where blocks do."""
    solids, low, high = [], np.full(3, 1e9), np.full(3, -1e9)
    for s in sections:
        solids += s.level().solids()[:1]
        low, high = np.minimum(low, s.walks.min(0) - BELOW), np.maximum(high, s.walks.max(0) + ABOVE)
    return masonry.settled(solids, shift, low + shift, high + shift)


class Journey:
    def __init__(self, kit: H3EKArchive, out: Path, name: str, materials, shaders, say=lambda *_: None) -> None:
        self.kit, self.name, self.materials, self.shaders, self.say = kit, name, materials, shaders, say
        self.title, self.path, self.start = maps.LEVELS[name]
        self.folder = out / "maps"
        (self.folder / name).mkdir(parents=True, exist_ok=True)
        self.scenario = TagFile(kit.read(f"tags/{self.path}.scenario")).root
        self.sections = [s for s in (Section(kit, self.path, self.scenario, i) for i in range(len(self.scenario["structure bsps"]))) if len(s.walks) > 60]
        lowest = min(np.floor(s.walks[:, 1].min()) for s in self.sections)
        self.shift = settled(self.sections, np.array([0.0, 8 + BELOW - lowest, 0.0]))
        self.pictures: set[str] = set()
        self.sown = greenery.Sown(kit, self.path, self.scenario)
        self.signs = marks.Marks(kit, shaders, self.scenario, self.shift)
        self.say("sections", len(self.sections), "shift", self.shift.tolist())

    # ------------------------------------------------------------------ one section

    def section(self, own: Section, work: Path, workers: int = 1) -> None:
        """Writes what is seen of a section; what the ground needs of it goes to ``work``. What is there already stays."""
        started = time.monotonic()
        if (work / f"{own.name}.npz").exists():
            return
        level = own.level()
        root = level.root
        pieces, solids = list(level.pieces()), level.solids()
        names = [m["render method"] for m in root["materials"]]
        looks = [self.materials(n.group, n.path) if n else None for n in names]
        shaders, opaque = [(n.group, n.path) if n else None for n in names], [maps._opaque(n, l) for n, l in zip(names, looks)]
        built = masonry.buildable(solids, self.shift)
        boxes = [(np.floor(a + self.shift).astype(int), np.floor(b + self.shift).astype(int)) for a, b in parts(own.walks)]
        look, pictures = level.far(self.materials, self.shift, pieces, built, opaque, boxes)
        self._write(f"{own.name}.look", look)
        self.say(own.name, len(pieces), "pieces", len(boxes), "parts", round(time.monotonic() - started))
        pages = level.pages()
        rows = [{"name": f"{own.name}_{n}", "low": low.tolist(), "size": (high - low).tolist()} for n, (low, high) in enumerate(boxes)]

        def build_part(item: tuple[int, tuple[np.ndarray, np.ndarray]]) -> None:
            number, (low, high) = item
            part = f"{own.name}_{number}"
            if (work / f"{part}.npz").exists():
                return
            rim = np.array([RIM, 0, RIM])
            build = masonry.Masonry(pieces, solids, shaders, opaque, own.walks, self.shift, low - rim, high + rim, built=built)
            part_look, wants = level.look(self.materials, build, pieces, pages, self.signs, (low, high))
            self._write(f"{part}.look", part_look)
            plants, more = greenery.write(self.sown, build, pages, (low, high))
            self._write(f"{part}.green", plants)
            self._write(f"{part}.light", _glow(build, pages))
            cells = build.cells(lambda i: level._stuff(names[i]) if names[i] else "")
            core = tuple(slice(int(a), int(b)) for a, b in zip(low - build.low, high - build.low))
            plain = build.plain[((build.plain[:, :3] + build.low >= low) & (build.plain[:, :3] + build.low < high)).all(1)]
            files.arrays(work / f"{part}.npz", low=low, cells=cells[core], kinds=grounds.known(build)[core], pictures=json.dumps(sorted(wants | more)),
                         faces=np.column_stack([plain[:, :3] + build.low, plain[:, 4]]))
            self.say(part, "box", (high - low).tolist(), "blocks", int((cells[core] > 0).sum()), "look", round(len(part_look) / 1e6), "MB", round(time.monotonic() - started))

        todo = list(enumerate(boxes))
        if workers > 1 and len(todo) > 1:
            # NumPy, SciPy, and zlib release the GIL, so threading parallelizes parts without pickling BSP geometry.
            with ThreadPoolExecutor(max_workers=min(workers, len(todo))) as pool:
                for _ in pool.map(build_part, todo):
                    pass
        else:
            for item in todo:
                build_part(item)
        low, high = np.min([b[0] for b in boxes], 0), np.max([b[1] for b in boxes], 0)
        cubes = own.row["cubemap bitmap group reference"]
        taken = mirrors.write(self.kit, cubes, self._cubes(level, cubes), self.shift, low, high - low, CUBE) if cubes else None
        if taken is not None:
            self._write(f"{own.name}.mirror", taken)
        corners, kinds, flags = self._faces(level, solids, built, boxes)
        text = {"name": own.name, "parts": rows, **maps.weather(self.kit, self.scenario, own.number, self.shift), "airs": air.places(self.scenario, root, self.shift, low, high - low, own.number, CUBE)}
        files.arrays(work / f"{own.name}.npz", corners=corners, kinds=np.array(kinds), flags=flags, text=json.dumps(text), pictures=json.dumps(sorted(pictures)))
        self.say(own.name, "done", round(time.monotonic() - started))

    def _write(self, name: str, data: bytes) -> None:
        files.put(self.folder / self.name / name, data)

    def _cubes(self, level: maps.Level, ref) -> np.ndarray:
        """Where the pictures of what is around were taken that belong to a section: those that lie in the open there."""
        whole = level.solids()[0]
        places = np.array([space.points(c["cubemap position"])[0] for c in self.scenario["cubemaps"]])
        return places[~whole.holds(places + self.shift, self.shift)]

    def _faces(self, level: maps.Level, solids, built, boxes):
        """What of a section is walked on without being made of blocks."""
        worn = level.root["collision materials"]
        stuff = [level._stuff(m["render method"]) for m in worn] + ["hard_terrain_stone"]
        glass = np.array([bool(m["render method"]) and "glass" in m["render method"].path.rpartition("/")[2] for m in worn] + [False])
        # Where one section goes over into the next there is a face nobody is to notice.
        seam = np.array([m["seam mapping index"] >= 0 for m in worn] + [False])
        corners, kinds, flags = [], [], []
        for i, solid in enumerate(solids):
            tri, material, flag = solid.triangles(self.shift)
            if not len(tri):
                continue
            material = np.where((material < 0) | (material >= len(worn)), len(worn), material)
            keep = np.zeros(len(tri), bool)
            for low, high in boxes:
                keep |= ((tri.max(1) > low) & (tri.min(1) < high)).all(1)
            keep &= ~seam[material]
            if i == 0 or built[i]:
                keep &= glass[material]
            corners.append(tri[keep])
            kinds += [stuff[int(m)] for m in material[keep]]
            flags.append(flag[keep])
        return np.concatenate(corners).reshape(-1, 3).astype("<f4"), kinds, np.concatenate(flags).astype(np.uint8)

    # ------------------------------------------------------------------ all of them together

    def ground(self, work: Path) -> dict[str, Any]:
        """Puts the ground of every section together; returns what the text says of them."""
        bricks, corners, kinds, flags, faces, texts, rooms, wholes = grounds.Bricks(), [], [], [], [], [], [], []
        names: dict[str, int] = {}
        for own in self.sections:
            whole = own.level().solids()[0]
            wholes.append(whole)
            with np.load(work / f"{own.name}.npz", allow_pickle=False) as some:
                texts.append(json.loads(str(some["text"])))
                self.pictures |= set(json.loads(str(some["pictures"])))
                corners.append(some["corners"])
                kinds.append(np.array([names.setdefault(str(k), len(names)) for k in some["kinds"]], np.uint8))
                flags.append(some["flags"])
            for part in texts[-1]["parts"]:
                with np.load(work / f"{part['name']}.npz", allow_pickle=False) as some:
                    self.pictures |= set(json.loads(str(some["pictures"])))
                    faces.append(some["faces"])
                    low, kinds_ = some["low"], some["kinds"]
                    first = np.floor_divide(low, CUBE)
                    room = self._room(whole, first, -np.floor_divide(-(low + kinds_.shape), CUBE) - first)
                    rooms.append((len(texts), first, room))
                    # What is open beyond a section's own walls is not for it to say.
                    own_ = np.kron(room > 0, np.ones((CUBE,) * 3, bool))[tuple(slice(int(a), int(a) + n) for a, n in zip(low - first * CUBE, kinds_.shape))]
                    bricks.add(low, some["cells"], np.where((kinds_ == OPEN) & ~own_, 0, kinds_).astype(np.uint8))
        for part in (p for t in texts for p in t["parts"]):
            with np.load(work / f"{part['name']}.npz", allow_pickle=False) as some:
                faces.append(bricks.bare(some["low"], some["cells"], some["kinds"]))
        faces, corners = np.unique(np.concatenate(faces), axis=0), np.concatenate(corners)
        low = np.min([p["low"] for t in texts for p in t["parts"]], 0)
        high = np.max([np.add(p["low"], p["size"]) for t in texts for p in t["parts"]], 0)
        bricks.back(low, high, lambda points: self._outside(wholes, points))
        faces = bricks.shown(faces, low, high)
        data = grounds.written(corners, np.concatenate(kinds), np.concatenate(flags), list(names), bricks, faces, low, high)
        files.put(self.folder / f"{self.name}.ground", data)
        self.say("ground", len(corners) // 3, "faces", len(bricks.blocks), "bricks", len(faces), "plain", round(len(data) / 1e6), "MB")
        return {"sections": texts, "where": _where(rooms, low, high, [t["name"] for t in texts])}

    def _outside(self, wholes: list[masonry.Solid], points: np.ndarray) -> np.ndarray:
        """Which places are in no section at all."""
        out = np.ones(len(points), bool)
        for whole in wholes:
            out[out] = whole.holds(points[out], self.shift)
        return out

    def _room(self, whole: masonry.Solid, first: np.ndarray, size: np.ndarray) -> np.ndarray:
        """In how many of a few spots of each cube one is inside of a section."""
        corner = (np.stack(np.meshgrid(*(np.arange(n) for n in size), indexing="ij"), -1).reshape(-1, 3) + first) * CUBE
        out = np.zeros(len(corner), np.int32)
        for off in ((0.5, 0.5, 0.5), (0.2, 0.2, 0.2), (0.8, 0.2, 0.8), (0.2, 0.8, 0.8), (0.8, 0.8, 0.2)):
            out += ~whole.holds(corner + np.array(off) * CUBE, self.shift)
        return out.reshape(size)

    def text(self, put: dict[str, Any]) -> None:
        """Writes what the level is like."""
        root = self.scenario
        at = {s.number: s.name for s in self.sections}
        sets = [{"name": z["name"], "sections": [at[i] for i in at if z["bsp zone flags"] >> i & 1]} for z in root["zone sets"]]
        starts = []
        for flag in root["cutscene flags"]:
            if re.fullmatch(re.escape(self.start).replace(r"\#", r"\d"), flag["name"]):
                place = space.points(flag["position"])[0] + self.shift
                starts.append([round(float(v), 3) for v in place] + [maps._yaw(flag["facing"][0])])
        kills = {root["trigger volumes"][k["trigger volume"]]["name"] for k in root["scenario kill triggers"] if 0 <= k["trigger volume"] < len(root["trigger volumes"])}
        volumes = {v["name"]: self._volume(v) for v in root["trigger volumes"]}
        text = {"title": self.title, "level": self.path, "shift": self.shift.tolist(), **put,
                "sets": [z for z in sets if z["sections"] and z["name"] != "all" and not z["name"].startswith("bsp_")], "starts": starts,
                "footholds": [[round(float(v), 1) for v in space.points(p["position (local)"])[0] + self.shift] for z in root["zones"] for p in z["firing positions"]],
                "falls": [_around(volumes[n]) for n in sorted(kills)], "volumes": volumes,
                "things": maps.things(self.kit, root, self.shift), "noises": air.noises(self.kit, root, self.shift)}
        files.put(self.folder / f"{self.name}.json", json.dumps(text, separators=(",", ":")))
        files.put(self.folder / self.name / "mission.json", json.dumps(missions.write(self.kit, root, self.shift), separators=(",", ":")))

    def _volume(self, box) -> list[float]:
        """A leaning box: its corner, then its three sides."""
        ahead, up = np.array(box["forward"], float), np.array(box["up"], float)
        axes = np.stack([ahead, np.cross(up, ahead), up]) * np.array(box["extents"], float)[:, None]
        sides = space.vectors(axes) * space.WU_TO_BLOCKS
        corner = space.points(box["position"])[0] + self.shift
        return [round(float(v), 3) for v in (*corner, *sides.reshape(-1))]


def _where(rooms, low: np.ndarray, high: np.ndarray, names: list[str]) -> dict[str, Any]:
    """Which section each cube of the level belongs to: the one that has most room there."""
    low, high = np.floor_divide(low, CUBE), -np.floor_divide(-high, CUBE)
    most, whose = np.zeros(high - low, np.int32), np.zeros(high - low, np.uint8)
    for number, first, room in rooms:
        to = tuple(slice(int(a), int(a) + n) for a, n in zip(first - low, room.shape))
        more = room > most[to]
        most[to], whose[to] = np.where(more, room, most[to]), np.where(more, number, whose[to])
    return {"names": names, "low": (low * CUBE).tolist(), "cells": (high - low).tolist(), "cell": CUBE,
            "which": base64.b64encode(zlib.compress(whose.transpose(1, 2, 0).tobytes(), 9)).decode()}


def export(kit: H3EKArchive, out: Path, name: str, materials, shaders, work: Path, say=lambda *_: None, workers: int = 1,
           step=lambda what, done, whole: None) -> None:
    """Writes a whole level. What was done before in ``work`` stays, so that it can be stopped and gone on with."""
    work.mkdir(parents=True, exist_ok=True)
    journey = Journey(kit, out, name, materials, shaders, say)
    for n, section in enumerate(journey.sections):
        step(f"Campaign level: {journey.title}", n, len(journey.sections) + 1)
        journey.section(section, work, workers=workers)
    step(f"Campaign level: {journey.title}", len(journey.sections), len(journey.sections) + 1)
    journey.text(journey.ground(work))
    files.put(out / "maps" / name / "pictures.json", json.dumps(sorted(journey.pictures)))


def pictures(out: Path, name: str) -> set[str] | None:
    """The pictures a level takes, or None when it has not been written yet."""
    known = out / "maps" / name / "pictures.json"
    return set(json.loads(known.read_text())) if known.exists() else None


def _around(volume: list[float]) -> list[float]:
    corner, sides = np.array(volume[:3]), np.array(volume[3:]).reshape(3, 3)
    all_ = np.array([corner + sum(sides[k] for k in range(3) if i >> k & 1) for i in range(8)])
    return [round(float(v), 2) for v in (*all_.min(0), *all_.max(0))]
