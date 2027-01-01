"""A multiplayer map as a place to stand in: how it looks, what is solid, what is lit how, and what stands where.

``maps/<name>.look`` is for whoever draws it::

    "HMP2" u32 header length, header (json), vertices, corners, light of vertices, light maps, and the same of its water

all but the header as ``packed.py`` has it. A vertex: position 3 x i32, texture place 2 x i32, normal i16x4, tangent
i16x4, light map place u16x2. Those lit one by one come first and have 16 half floats each in the light of vertices: the
constant term of red, green, blue and the red of the brightest light; the linear terms of red and its green; those of
green and its blue; those of blue and nothing. The light maps are Halo's own ten pictures, eight of the light all around
and two of the brightest.

``maps/<name>.ground`` is for whoever walks on it (``grounds.py``), ``maps/<name>.light`` how bright it is in between.

``maps/<name>.green`` is what grows there (``greenery.py``), ``maps/<name>.mirror`` what its metal mirrors (``mirrors.py``).

``maps/<name>.json`` says what stands about in it and what the place is like.

Everything is in the game's axes and blocks, moved by the header's ``shift`` so that it lies well in a world.
"""

from __future__ import annotations

import json
import math
import struct
from pathlib import Path
from typing import Any, Callable

import numpy as np

from converter.h3ek import air, bitmaps, deck, files, greenery, grounds, levels, marks, masonry, mirrors, models, objects, packed, solids, space, waters, wreck
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.tagfile import TagFile

#: Name in the game -> title, level.
MAPS = {
    "guardian": ("Guardian", "levels/multi/guardian/guardian"),
    "the_pit": ("The Pit", "levels/multi/cyberdyne/cyberdyne"),
    "valhalla": ("Valhalla", "levels/multi/riverworld/riverworld"),
    "last_resort": ("Last Resort", "levels/multi/zanzibar/zanzibar"),
    "narrows": ("Narrows", "levels/multi/chill/chill"),
    "high_ground": ("High Ground", "levels/multi/deadlock/deadlock"),
    "isolation": ("Isolation", "levels/multi/isolation/isolation"),
    "epitaph": ("Epitaph", "levels/multi/salvation/salvation"),
    "sandtrap": ("Sandtrap", "levels/multi/shrine/shrine"),
    "snowbound": ("Snowbound", "levels/multi/snowbound/snowbound"),
    "construct": ("Construct", "levels/multi/construct/construct"),
    "foundry": ("Foundry", "levels/dlc/warehouse/warehouse"),
    "rats_nest": ("Rat's Nest", "levels/dlc/armory/armory"),
    "standoff": ("Standoff", "levels/dlc/bunkerworld/bunkerworld"),
    "avalanche": ("Avalanche", "levels/dlc/sidewinder/sidewinder"),
    "blackout": ("Blackout", "levels/dlc/lockout/lockout"),
    "ghost_town": ("Ghost Town", "levels/dlc/ghosttown/ghosttown"),
    "cold_storage": ("Cold Storage", "levels/dlc/chillout/chillout"),
    "assembly": ("Assembly", "levels/dlc/descent/descent"),
    "orbital": ("Orbital", "levels/dlc/spacecamp/spacecamp"),
    "sandbox": ("Sandbox", "levels/dlc/sandbox/sandbox"),
    "citadel": ("Citadel", "levels/dlc/fortress/fortress"),
    "heretic": ("Heretic", "levels/dlc/midship/midship"),
    "longshore": ("Longshore", "levels/dlc/docks/docks"),
}
VERTEX = np.dtype([("position", "<f4", 3), ("uv", "<f4", 2), ("normal", "<i2", 4), ("tangent", "<i2", 4), ("map", "<u2", 2)])
#: The same for levels that are played along, and the flags players start at; ``journeys.py`` writes those.
LEVELS = {
    "sierra_117": ("Sierra 117", "levels/solo/010_jungle/010_jungle", "player#_cc_start"),
    "crows_nest": ("Crow's Nest", "levels/solo/020_base/020_base", "player#_start"),
    "tsavo_highway": ("Tsavo Highway", "levels/solo/030_outskirts/030_outskirts", "player#_cavern"),
    "the_storm": ("The Storm", "levels/solo/040_voi/040_voi", "teleport_factorya_player#"),
    "floodgate": ("Floodgate", "levels/solo/050_floodvoi/050_floodvoi", "player#_wt_start"),
    "the_ark": ("The Ark", "levels/solo/070_waste/070_waste", "flg_teleport_player_#"),
    "the_covenant": ("The Covenant", "levels/solo/100_citadel/100_citadel", "teleport_beach_player#"),
    "cortana": ("Cortana", "levels/solo/110_hc/110_hc", "start_player#"),
    "halo": ("Halo", "levels/solo/120_halo/120_halo", "player#_start"),
}
#: Rooms out of a level that are places of their own -> title, level, which section, and in Halo's units their middle, how far they
#: reach each way, and the flags one comes in by, or places for that.
ROOMS = {"control_room": ("Control Room", "levels/solo/120_halo/120_halo", 5, (-118.6, -450.0, 8.0), (40.0, 44.0, 34.0), "control_room_player"),
         "dawn": ("Forward Unto Dawn", "levels/solo/130_epilogue/130_epilogue", 1, (-24.6, 118.7, 1.2), (16.5, 8.0, 4.0), "cin_flag_corridor")}
#: The same rooms after the crash, with what ``deck.py`` adds to them.
ROOMS["wreck"] = ("The Wreck", *ROOMS["dawn"][1:])
#: Those of them that stay as Bungie made them, to the last curve: none of it becomes blocks.
WHOLE = {"dawn", "wreck"}
#: What the pictures of waves are called when they are all on one.
SHEET = "_sheet"
#: What is drawn together is no bigger than this many blocks.
PIECE = 24
#: How far from its middle a level that is played along reaches.
LONG = 1200
#: Seams of a material that nobody is to see.
UNSEEN = ("z_invis", "z_null_light")
#: The fourth number of a normal: 0 for what goes with the block it is in, this for what lies on a block, more for fixtures.
SKIN = 1


def _welded(some: list) -> tuple[np.ndarray, np.ndarray | None, np.ndarray]:
    """All of a heap as one, with every corner that is there more than once kept only once, in the order they come in."""
    v = np.concatenate([s[0] for s in some])
    t = None if some[0][1] is None else np.concatenate([np.asarray(s[1]).astype("<f2") for s in some])
    first = np.cumsum([0, *(len(s[0]) for s in some[:-1])])
    i = np.concatenate([s[2].reshape(-1) + n for s, n in zip(some, first)])
    whole = v.view(np.uint8).reshape(len(v), -1)
    if t is not None:
        whole = np.concatenate([whole, t.view(np.uint8).reshape(len(t), -1)], 1)
    whole = np.ascontiguousarray(whole)
    _, at, back = np.unique(whole.view([("", np.void, whole.shape[1])]).reshape(-1), return_index=True, return_inverse=True)
    order = np.argsort(at)
    place = np.empty(len(at), np.int64)
    place[order] = np.arange(len(at))
    at = at[order]
    return v[at], None if t is None else t[at], place[back.reshape(-1)][i]


class _Book:
    """
    Triangles sorted into what is drawn together.

    :param sorted_to: what lies further off than this many blocks is not sorted by where it is
    """

    def __init__(self, sorted_to: int = 24 * PIECE) -> None:
        self.heaps: dict[tuple, list] = {}
        self.sorted_to = sorted_to

    def put(self, what: str, mapped: bool, material: int, clear: int, vertices, terms, run, part: int = -1) -> None:
        """
        :param what: ``skin`` lies on blocks, ``made`` is as Bungie made it
        :param part: the part of a long level whose blocks stand for it once they are there
        """
        middle = vertices["position"][run].mean(1)
        if not len(middle):
            return
        cell = np.floor(middle / PIECE).astype(int)
        # What lies far off is seen as a whole.
        cell[np.abs(cell).max(1) > self.sorted_to // PIECE] = 999 if self.sorted_to > 99 * PIECE else 99
        for c in np.unique(cell, axis=0):
            some = run[(cell == c).all(1)].reshape(-1)
            used, back = np.unique(some, return_inverse=True)
            self.heaps.setdefault((what, mapped, material, clear, part, *c.tolist()), []).append(
                (vertices[used], None if terms is None else terms[used], back))

    def written(self) -> tuple[list, list, list, list[dict[str, Any]]]:
        """Vertices, triangles, light of vertices and what the header says of each heap."""
        all_v, all_i, all_t, rows, v0, i0 = [], [], [], [], 0, 0
        order = sorted(self.heaps.items(), key=lambda h: (h[0][1], h[0][0], h[0][2:]))
        for (what, mapped, material, clear, part, *_), some in order:
            start = i0
            v, t, i = _welded(some)
            all_v.append(v)
            all_i.append((i + v0).astype("<u4"))
            if t is not None:
                all_t.append(t)
            low, high = v["position"].min(0), v["position"].max(0)
            v0 += len(v)
            i0 += len(i)
            rows.append({"material": material, "start": start, "count": i0 - start, "box": [round(float(x), 2) for x in (*low, *high)],
                         **({"map": 1} if mapped else {}), **({"mark" if what == "mark" else "clear": 1} if clear else {}),
                         **({"skin": 1} if what == "skin" else {}), **({"part": part} if part >= 0 else {})})
        return all_v, all_i, all_t, rows


class Level:
    """
    A level with its light, or one of the parts a long level is made of.

    :param scenario: its scenario when that has been read already
    """

    def __init__(self, kit: H3EKArchive, path: str, part: int = 0, scenario=None) -> None:
        self.kit, self.path = kit, path
        self.scenario = scenario or TagFile(kit.read(f"tags/{path}.scenario")).root
        name = self.scenario["structure bsps"][part]["structure bsp"].path
        self.shell = levels.Shell(kit.read(f"tags/{name}.scenario_structure_bsp"))
        self.root = self.shell.root
        self._unlit: bool | None = None
        #: Which faces are to be left out, because something else goes on there; or None.
        self.shut: Callable[[np.ndarray], np.ndarray] | None = None
        folder, _, own = name.rpartition("/")
        found = [n for n in kit.entries if n.startswith(f"tags/{folder}/") and n.endswith(".scenario_lightmap_bsp_data")]
        found.sort(key=lambda n: not n.endswith(f"/{own}.scenario_lightmap_bsp_data"))
        self.light = TagFile(kit.read(found[0])).root if found else None
        if self.light is not None and len(self.light["clusters"]) != len(self.root["clusters"]):
            # In Halo's epilogue each part's light goes by the name of another part.
            for other in found[1:]:
                light = TagFile(kit.read(other)).root
                if light["bsp reference index"] == part and len(light["clusters"]) == len(self.root["clusters"]):
                    self.light = light

    # ------------------------------------------------------------------ what is seen

    def _single(self) -> np.ndarray:
        """Light for what the kit has none for: the middle of all it has."""
        if self.unlit():
            return np.asarray(_terms(self.light["probes"].array()), float)[self._shining()].mean(0).astype("<f2")
        every = [v for block in self.light["bsp per-vertex data"] for v in _terms(block["lightprobe data"].array())]
        return np.median(np.array(every), 0).astype("<f2") if every else np.zeros(16, "<f2")

    def _shining(self) -> np.ndarray:
        """Which of the lights for single things are not black."""
        return np.asarray(_terms(self.light["probes"].array()), float)[:, :3].mean(1) > 1e-3 if len(self.light["probes"]) else np.zeros(0, bool)

    def unlit(self) -> bool:
        """Whether nobody ever had it lit, as the ship at the end: only lamps that move about shine there, and a few things were left a glimmer."""
        if self._unlit is None:
            shining = self._shining()
            self._unlit = bool(shining.any() and shining.mean() < 0.1 and self.pages()[..., :3].max() <= 0.0)
        return self._unlit

    def warm(self) -> levels.Shell:
        """The level's own meshes as they were cut up for their light."""
        warm = levels.Shell.__new__(levels.Shell)
        warm.root, warm.geometry, warm.known, warm.definitions = self.root, self.light["imported geometry"], {}, []
        warm.boxes = levels._boxes(warm.geometry)
        return warm

    def pieces(self):
        """Every mesh where it stands, with its light."""
        cooked = self.light["imported geometry"]
        warm = self.warm()
        rest, dark = self._single(), self.unlit()
        for number, cluster in enumerate(self.root["clusters"]):
            index = cluster["mesh index"]
            found = warm.mesh(index, -1) if index >= 0 else None
            if found is None:
                continue
            on = not dark and self.light["clusters"][number]["lightprobe texture array index"] >= 0
            places = np.asarray(cooked["per mesh temporary"][index]["raw vertices"].array()["lightmap texcoord"], float)
            yield masonry.Piece(found[0], places if on else None, None if on else np.tile(rest, (len(found[0]), 1)), found[1], found[2], -1)
        maps = cooked["per_instance_lightmap_texcoords"]
        blocks = self.light["bsp per-vertex data"]
        lit = self.light["instances"]
        probes = _terms(self.light["probes"].array()) if len(self.light["probes"]) else []
        for number, one in enumerate(self.root["instanced geometry instances"]):
            kind = one["instance definition"]
            if not 0 <= kind < len(self.shell.definitions):
                continue
            what = self.shell.definitions[kind]
            found = self.shell.mesh(what["mesh index"], what["compression index"])
            if found is None:
                continue
            row, block, probe = one["lightmap texcoord block index"], -1, -1
            if number < len(lit):
                block, probe = lit[number]["pervertex block index"], lit[number]["probe block index"]
            painted = row >= 0 and lit[number]["lightprobe texture array index"] >= 0
            if painted and len(maps[row]["texture coordinates"]) != len(found[0]):
                # Its light took more seams than its look: the kit keeps it a second time, cut along those.
                found = warm.mesh(what["mesh index"], what["compression index"]) or found
            vertices, indices, parts = found
            matrix = np.stack([np.array(one["forward"]), np.array(one["left"]), np.array(one["up"])], 1) * one["scale"]
            vertices = levels._placed(vertices, matrix, np.array(one["position"]))
            places, terms = None, None
            if painted and len(maps[row]["texture coordinates"]) == len(vertices):
                places = np.asarray(maps[row]["texture coordinates"].array()["lightmap texcoord"], float)
            elif block >= 0 and len(blocks[block]["lightprobe data"]) == len(vertices):
                terms = _terms(blocks[block]["lightprobe data"].array())
            elif 0 <= probe < len(probes):
                terms = np.tile(probes[probe], (len(vertices), 1))
            if dark or places is None and terms is None:
                terms = np.tile(rest, (len(vertices), 1))
            yield masonry.Piece(vertices, places, terms, indices, parts, number)

    def solids(self) -> list[masonry.Solid]:
        """What is solid: the level itself, then everything set down in it in the order of its list."""
        def one(bsp, matrix=None, place=None) -> masonry.Solid:
            planes = np.array([p["plane"] for p in bsp["planes"]], float).reshape(-1, 4)
            nodes = masonry.forks(bsp["bsp3d nodes"])
            points = np.array([v["point"][:3] for v in bsp["vertices"]], float).reshape(-1, 3)
            return masonry.Solid(planes, nodes, points, self._faces(bsp, None, None)[1], matrix, place)

        raw = self.root["resource interface"]["raw_resources"][0]["raw_items"]
        out = [one((raw["collision bsp"] if len(raw["collision bsp"]) else raw["large collision bsp"])[0])]  # a large one differs only in how it counts
        known: dict[int, masonry.Solid] = {}
        for thing in self.root["instanced geometry instances"]:
            kind = thing["instance definition"]
            if not 0 <= kind < len(self.shell.definitions):
                out.append(masonry.Solid(np.zeros((0, 4)), np.zeros(0, np.int64), np.zeros((0, 3)), []))
                continue
            if kind not in known:
                known[kind] = one(self.shell.definitions[kind]["collision info"])
            matrix = np.stack([np.array(thing["forward"]), np.array(thing["left"]), np.array(thing["up"])], 1) * thing["scale"]
            out.append(known[kind]._replace(matrix=matrix, place=np.array(thing["position"])))
        return out

    def look(self, materials, build: masonry.Masonry, pieces: list[masonry.Piece], pages: np.ndarray, signs: marks.Marks | None = None, core=None) -> tuple[bytes, set[str]]:
        """
        The file for whoever draws it, and the pictures it takes.

        :param pages: :meth:`pages`
        :param core: for a part of something larger: the low and high corner of what of ``build`` is its own. Its light
            maps, its water and what lies beyond the blocks are in :meth:`far`.
        """
        names = [m["render method"] for m in self.root["materials"]]
        book = _Book() if core is None else _Book(LONG)

        def flat(rows, at, normal, tangent, turn, count, stuff, what="skin", kind=SKIN) -> None:
            if signs is not None and what == "skin":
                signs.take(at, normal, count, rows[:, :, 2:20], SKIN)
            on = np.arange(at.shape[1])[None] < count[:, None]
            number = np.zeros(on.shape, np.int64)
            number[on] = np.arange(on.sum())
            made = np.zeros(int(on.sum()), VERTEX)
            made["position"], made["uv"] = at[on], rows[on][:, :2]
            made["normal"][:, :3] = np.rint(np.repeat(normal[:, None], on.shape[1], 1)[on] * 32767)
            made["normal"][:, 3] = np.repeat(np.broadcast_to(kind, len(at)), count)
            made["tangent"][:, :3], made["tangent"][:, 3] = np.rint(tangent[on] * 32767), np.repeat(turn * 32767, count)
            lit = rows[:, 0, 2] > -0.5
            made["map"] = np.rint(np.clip(np.where(np.repeat(lit, count)[:, None], rows[on][:, 2:4], 0), 0, 1) * 65535)
            terms = rows[on][:, 4:20]
            for k in range(1, on.shape[1] - 1):
                has = count > k + 1
                run = np.stack([number[has, 0], number[has, k], number[has, k + 1]], 1)
                for mapped in (True, False):
                    for material in np.unique(stuff[has][lit[has] == mapped]):
                        some = (lit[has] == mapped) & (stuff[has] == material)
                        book.put(what, mapped, int(material), int(what != "skin"), made, None if mapped else terms, run[some])

        if core is not None:
            cell = build.faces[:, :3] + build.low
            build.faces = build.faces[((cell >= core[0]) & (cell < core[1])).all(1)]
        if len(build.faces):
            build.skin(flat, pages)
        fixtures = []
        for piece in pieces:
            stays = not build.built[piece.instance + 1]
            made = np.zeros(len(piece.vertices), VERTEX)
            for f in ("position", "uv", "normal", "tangent"):
                made[f] = piece.vertices[f]
            made["position"] += build.shift
            made["normal"][:, 3] = 0
            if piece.places is not None:
                made["map"] = np.rint(np.clip(piece.places, 0, 1) * 65535)
            if core is not None and not _over(made["position"][piece.indices.astype(np.int64).reshape(-1, 3)], core).any():
                continue
            if stays:
                made["normal"][:, 3] = SKIN + 1 + len(fixtures)
                fixtures.append(build.holding(made["position"]))
            if stays and signs is not None and piece.instance >= 0:
                self._marked(signs, build, piece, made)
            for part in piece.parts:
                name = names[part["material"]]
                if not name or name.group == "rmw " or any(u in name.path for u in UNSEEN):
                    continue
                run = piece.indices[part["start"]:part["start"] + part["count"]].astype(np.int64).reshape(-1, 3)
                clear = part.get("clear", 0)
                if self.shut is not None:
                    run = run[~self.shut(made["position"][run].astype(float))]
                if core is not None:
                    run = run[_over(made["position"][run], core)]
                if not len(run):
                    continue
                if stays or clear or not build.opaque[part["material"]]:
                    book.put("made", piece.places is not None, part["material"], clear, made, piece.terms, run)
                    continue
                if core is not None:
                    continue
                # What of it lies beyond the blocks.
                p = made["position"][run]
                run = run[((p < build.low) | (p > build.high)).any((1, 2))]
                if len(run):
                    book.put("made", piece.places is not None, part["material"], 0, *_cut_up(made, piece.terms, run, masonry.outside, build.low, build.high))
        for look, kind, at, uv, normal, side, count, rest in signs.found if signs is not None else ():
            across = np.repeat(side[:, None], at.shape[1], 1)
            across = across - np.einsum("ikj,ij->ik", across, normal)[:, :, None] * normal[:, None]
            across /= np.maximum(np.linalg.norm(across, axis=2, keepdims=True), 1e-9)
            flat(np.concatenate([uv, rest], 2), at, normal, across, -np.ones(len(at)), count, np.full(len(at), len(names) + look), "mark", kind)
        extra = {"fixtures": fixtures}
        if core is not None:
            extra |= {"low": build.low.tolist(), "size": build.size.tolist()}
        return self._file(materials, book, signs.looks if signs is not None else [], extra, build.shift if core is None else None)

    def far(self, materials, shift: np.ndarray, pieces: list[masonry.Piece], built: list[bool], opaque: list[bool], cores: list) -> tuple[bytes, set[str]]:
        """
        All of it as Bungie made it, with its water and its light maps: what is seen of the parts whose blocks are not
        there, and of what never becomes blocks. What stands where such a part has its blocks says which part that is.
        """
        names = [m["render method"] for m in self.root["materials"]]
        book = _Book(LONG)
        for piece in pieces:
            stays = piece.instance >= 0 and not built[piece.instance + 1]
            made = np.zeros(len(piece.vertices), VERTEX)
            for f in ("position", "uv", "normal", "tangent"):
                made[f] = piece.vertices[f]
            made["position"] += shift
            made["normal"][:, 3] = 0
            if piece.places is not None:
                made["map"] = np.rint(np.clip(piece.places, 0, 1) * 65535)
            mapped = piece.places is not None
            for part in piece.parts:
                name = names[part["material"]]
                if not name or name.group == "rmw " or any(u in name.path for u in UNSEEN):
                    continue
                run = piece.indices[part["start"]:part["start"] + part["count"]].astype(np.int64).reshape(-1, 3)
                clear, vertices, terms = part.get("clear", 0), made, piece.terms
                for number, core in enumerate(cores):
                    if not len(run):
                        break
                    if stays or clear or not opaque[part["material"]]:
                        on = _over(vertices["position"][run], core)
                        if on.any():
                            book.put("made", mapped, part["material"], clear, vertices, terms, run[on], number)
                            run = run[~on]
                        continue
                    p = vertices["position"][run]
                    if not ((p.max(1) > core[0]) & (p.min(1) < core[1])).all(1).any():
                        continue
                    book.put("made", mapped, part["material"], 0, *_cut_up(vertices, terms, run, masonry.within, *core), number)
                    vertices, terms, run = _cut_up(vertices, terms, run, masonry.outside, *core)
                if len(run):
                    book.put("made", mapped, part["material"], clear, vertices, terms, run)
        return self._file(materials, book, [], {"fixtures": []}, shift)

    def _file(self, materials, book: _Book, more: list, extra: dict[str, Any], shift: np.ndarray | None) -> tuple[bytes, set[str]]:
        """
        :param more: looks of materials that are not the level's own
        :param shift: where its water lies; None leaves the water and the light maps to another file
        """
        names = [m["render method"] for m in self.root["materials"]]
        vertices, indices, terms, rows = book.written()
        wet, waves = waters.surface(self, shift, names) if shift is not None else ({"vertices": 0, "indices": 0, "parts": []}, b"")
        worn = {r["material"] for r in (*rows, *wet["parts"])}
        looks = [materials(n.group, n.path) if n and i in worn else None for i, n in enumerate(names)] + more
        for i in {r["material"] for r in wet["parts"]}:
            of = looks[i]["maps"]
            looks[i] = {**looks[i], "maps": {k: {**m, "tex": m["tex"] + SHEET} if k in waters.WAVES else m for k, m in of.items()}}
        maps = b""
        size = [0, 0]
        for ref in ("lightprobe texture reference", "dominant light intensity texture reference") if shift is not None else ():
            data, size = _pages(self.kit.read(f"tags/{self.light[ref].path}.bitmap"))
            maps += data
        header = {
            "vertices": sum(map(len, vertices)), "lit": sum(map(len, terms)), "indices": sum(map(len, indices)), "parts": rows, "materials": looks,
            "map": size, "ranges": [round(float(self.light["compression vectors"][i]["vector"][0]), 6) for i in range(0, 10, 2)], "water": wet, **extra,
        }
        text = json.dumps(header, separators=(",", ":")).encode()
        text += b" " * (-len(text) % 4)
        flat = np.concatenate(vertices) if vertices else np.zeros(0, VERTEX)
        flat["tangent"] = packed.coarse(flat["tangent"], 8)
        flat["map"] = packed.coarse(flat["map"], 3)  # an eighth of a dot of the largest light map
        lit = np.concatenate(terms) if terms else np.zeros((0, 16), "<f2")
        body = packed.rows(packed.steps(flat, position=packed.PLACE, uv=packed.PICTURE)) + packed.corners(np.concatenate(indices) if indices else np.zeros(0, "<u4")) \
            + packed.rows(packed.coarse(lit.view("<u2"), 4)) + packed.rows(np.frombuffer(maps, np.uint8).reshape(-1, 16)) + waves
        return b"HMP2" + struct.pack("<I", len(text)) + text + body, {m["tex"] for look in looks if look for m in look["maps"].values()}

    def _marked(self, signs: marks.Marks, build: masonry.Masonry, piece: masonry.Piece, made: np.ndarray) -> None:
        """Shows the decals what stays as Bungie made it."""
        run = [piece.indices[p["start"]:p["start"] + p["count"]] for p in piece.parts if build.opaque[p["material"]] and not p.get("clear")]
        if not run:
            return
        run = np.concatenate(run).astype(np.int64).reshape(-1, 3)
        at = made["position"][run].astype(float)
        normal = np.cross(at[:, 1] - at[:, 0], at[:, 2] - at[:, 0])
        size = np.linalg.norm(normal, axis=1)
        run, at, normal = run[size > 1e-9], at[size > 1e-9], normal[size > 1e-9] / size[size > 1e-9][:, None]
        rest = np.zeros((*run.shape, 18))
        if piece.places is not None:
            rest[..., :2] = piece.places[run]
        else:
            rest[..., 0], rest[..., 2:] = -1, piece.terms[run]
        signs.take(at, normal, np.full(len(run), 3), rest, int(made["normal"][0, 3]))

    # ------------------------------------------------------------------ what is solid

    def _faces(self, bsp, matrix, place):
        points = np.array([v["point"][:3] for v in bsp["vertices"]], float).reshape(-1, 3)
        faces = []
        for i, face in enumerate(bsp["surfaces"]):
            if face["first edge"] == -1:
                continue
            faces.append((solids._side(points, solids._corners(bsp, face["first edge"], i), bsp, face["plane"]), face["material"], face["flags"]))
        if matrix is not None:
            points = points @ matrix.T + place
        return points, faces

    def pages(self) -> np.ndarray:
        """The light map as plain numbers, the 16 of a vertex for every spot."""
        halves = []
        for ref in ("lightprobe texture reference", "dominant light intensity texture reference"):
            image = bitmaps.images(bitmaps.convert(self.kit.read(f"tags/{self.light[ref].path}.bitmap")))[0]
            halves += [np.asarray(bitmaps.decode(image, i), float) for i in range(image["layers"])]
        ranges = [float(self.light["compression vectors"][i]["vector"][0]) for i in range(0, 10, 2)]
        terms = []
        for k in range(5):
            a, b = halves[k * 2] / 255.0, halves[k * 2 + 1] / 255.0
            terms.append(((a[..., :3] + b[..., :3]) * 2 - 2) * (a[..., 3] * b[..., 3] * ranges[k])[..., None])
        out = np.zeros((*terms[0].shape[:2], 16))
        out[..., 0:3], out[..., 3] = terms[0], terms[4][..., 0]
        for c in range(3):
            out[..., 4 + c * 4], out[..., 5 + c * 4], out[..., 6 + c * 4] = terms[1][..., c], terms[2][..., c], terms[3][..., c]
        out[..., 7], out[..., 11] = terms[4][..., 1], terms[4][..., 2]
        return out

    def ground(self, build: masonry.Masonry, solids: list[masonry.Solid]) -> bytes:
        """The file for whoever walks on it: the blocks, and the faces of what is not made of blocks."""
        worn = [m["render method"] for m in self.root["collision materials"]]
        stuff = [self._stuff(m) for m in worn]
        glass = np.array([bool(m) and "glass" in m.path.rpartition("/")[2] for m in worn] + [False])
        names: list[str] = []
        known: dict[str, int] = {}

        def number(i: int) -> int:
            name = stuff[i] if 0 <= i < len(stuff) else "hard_terrain_stone"
            if name not in known:
                known[name] = len(names)
                names.append(name)
            return known[name]

        corners, kinds, flags = [], [], []
        for i, solid in enumerate(solids):
            tri, material, flag = solid.triangles(build.shift)
            material = np.where((material < 0) | (material >= len(worn)), len(worn), material)
            keep = ((tri.max(1) > build.low) & (tri.min(1) < build.high)).all(1) if len(tri) else np.zeros(0, bool)
            if build.built[i]:
                keep &= glass[material]
            if self.shut is not None and len(tri):
                keep &= ~self.shut(tri)
            corners.append(tri[keep])
            kinds += [number(int(m)) for m in material[keep]]
            flags.append(flag[keep])
        corners = np.concatenate(corners).reshape(-1, 3)
        # Bungie's name for what each block's surface is made of, by its shader.
        methods = [m["render method"] for m in self.root["materials"]]
        cells = build.cells(lambda i: self._stuff(methods[i]) if methods[i] else "")
        bricks = grounds.Bricks()
        bricks.add(build.low, cells, grounds.known(build))
        bricks.back(build.low, build.high, lambda points: solids[0].holds(points, build.shift))
        plain = bricks.shown(np.column_stack([build.plain[:, :3] + build.low, build.plain[:, 4]]), build.low, build.high)
        return grounds.written(corners, np.array(kinds, np.uint8), np.concatenate(flags), names, bricks, plain, build.low, build.high)

    def _stuff(self, method) -> str:
        """Halo's name for what a surface is made of."""
        if not method:
            return "hard_terrain_stone"
        kind = {"rmsh": "shader", "rmtr": "shader_terrain", "rmfl": "shader_foliage", "rmw ": "shader_water", "rmhg": "shader_halogram",
                "rmd ": "shader_decal", "rmct": "shader_custom"}.get(method.group, "shader")
        name = f"tags/{method.path}.{kind}"
        if name not in self.kit.entries:
            return "hard_terrain_stone"
        root = TagFile(self.kit.read(name)).root
        for field in ("material name", "material name 0", "material name 1"):
            if field in root.keys() and root[field]:
                return root[field]
        return "hard_terrain_stone"


def _over(corners: np.ndarray, core) -> np.ndarray:
    """Which triangles stand over a box, seen from above, by their middles."""
    middle = corners.mean(1)[:, [0, 2]]
    return ((middle >= np.asarray(core[0])[[0, 2]]) & (middle < np.asarray(core[1])[[0, 2]])).all(1)


def _cut_up(vertices, terms, run, how, low, high):
    """What of some triangles lies inside or outside of a box, as vertices, their light and triangles."""
    corner = vertices[run]
    rows = np.concatenate([corner["position"], corner["uv"], corner["normal"], corner["tangent"], corner["map"],
                           np.zeros((*run.shape, 0)) if terms is None else terms[run]], 2).astype(float)
    poly, count, _ = how(rows, low, high)
    on = np.arange(poly.shape[1])[None] < count[:, None]
    number = np.zeros(on.shape, np.int64)
    number[on] = np.arange(on.sum())
    flat = poly[on]
    made = np.zeros(len(flat), VERTEX)
    made["position"], made["uv"] = flat[:, :3], flat[:, 3:5]
    made["normal"], made["tangent"], made["map"] = np.rint(flat[:, 5:9]), np.rint(flat[:, 9:13]), np.rint(flat[:, 13:15])
    runs = [np.stack([number[count > k + 1, 0], number[count > k + 1, k], number[count > k + 1, k + 1]], 1) for k in range(1, on.shape[1] - 1)]
    return made, None if terms is None else flat[:, 15:31], np.concatenate(runs) if runs else np.zeros((0, 3), np.int64)


def _terms(raw: np.ndarray) -> np.ndarray:
    """Light of vertices as the 16 half floats the format names."""
    def half(name: str) -> np.ndarray:
        return np.asarray(raw[name]).astype("<i2").view("<f2").astype(float)

    r, g, b = (half(f"{c} lightprobe terms").reshape(len(raw), -1) for c in ("red", "green", "blue"))
    bright = [half(f"dominant light intensity {c}").reshape(-1) for c in "rgb"]
    out = np.zeros((len(raw), 16))
    out[:, 0], out[:, 1], out[:, 2], out[:, 3] = r[:, 0], g[:, 0], b[:, 0], bright[0]
    for i, (c, d) in enumerate(((r, bright[1]), (g, bright[2]), (b, None))):
        out[:, 4 + i * 4:7 + i * 4] = c[:, 1:4]
        if d is not None:
            out[:, 7 + i * 4] = d
    return out


def _pages(tag: bytes) -> tuple[bytes, list[int]]:
    """The largest picture of every page of a picture in pages, one after another as they are packed."""
    data = bitmaps.convert(tag)
    image = bitmaps.images(data)[0]
    width, height, layers = image["width"], image["height"], image["layers"]
    whole = bitmaps.chain_size(16, width, height, image["mips"])
    size = bitmaps.level_size(16, width, height)
    if image["format"] != 16:
        raise ValueError("light maps are expected to be packed as bc3")
    return b"".join(image["pixels"][i * whole:i * whole + size] for i in range(layers)), [width, height]


# ---------------------------------------------------------------------- what stands about

#: Lists of the scenario -> (what they are in the game, their palette).
PLACED = {"scenery": "scenery palette", "crates": "crate palette", "machines": "machine palette", "controls": "control palette",
          "vehicles": "vehicle palette", "weapons": "weapon palette", "equipment": "equipment palette", "effect scenery": "effect scenery palette"}
_TEAMS = 8


def _ref(row) -> Any:
    for k in row.keys():
        v = row[k]
        if hasattr(v, "path") and v:
            return v
    return None


#: One of each block for Forge, put aside where nobody was to see it.
FORGED = ("objects/multi/box_", "objects/multi/wall_")


class _Hold:
    """Which things of a level are fastened to another one, and where that holds them."""

    def __init__(self, kit: H3EKArchive, root) -> None:
        self.kit = kit
        self.names = root["object names"]
        self.skies = {sky["name"]: sky["sky"].path for sky in root["skies"] if sky["name"] >= 0}
        self.placed = {}
        for kind, palette in PLACED.items():
            if kind in root.keys():
                refs = [_ref(row) for row in root[palette]]
                for row in root[kind]:
                    if row["name"] >= 0 and 0 <= row["type"] < len(refs) and refs[row["type"]] is not None:
                        self.placed[row["name"]] = refs[row["type"]].path, KINDS[kind], row["object data"]
        self.known: dict[str, dict[str, tuple[np.ndarray, np.ndarray]]] = {}

    def _marks(self, what: str, kind: str) -> dict[str, tuple[np.ndarray, np.ndarray]]:
        if what not in self.known:
            out = self.known[what] = {}
            model = objects.object_struct(TagFile(self.kit.read(f"tags/{what}.{kind}")).root)["model"]
            render = TagFile(self.kit.read(f"tags/{model.path}.model")).root["render model"] if model else None
            if render:
                shape = TagFile(self.kit.read(f"tags/{render.path}.render_model")).root
                bind = space.bind_pose(shape["nodes"])
                for group in shape["marker groups"]:
                    if len(group["markers"]):
                        mark = group["markers"][0]
                        turn, at = bind[max(0, mark["node index"])]
                        out[group["name"]] = turn @ space.quat_matrix(mark["rotation"]), turn @ np.array(mark["translation"], float) + at
        return self.known[what]

    def place(self, what: str, kind: str, data) -> tuple[np.ndarray, np.ndarray, dict[str, str]]:
        """How something is turned and where it is, in Halo's axes, and for what hangs in the sky from which mark of what."""
        turn, at = levels.turn(*(float(v) for v in data["rotation"])), np.array(data["position"], float)
        to, there, here = data["parent id"]["parent object"], data["parent id"]["parent marker"], data["parent id"]["connection marker"]
        if to in self.skies:
            return turn, at, {"sky": f"map:{self.skies[to]}", "to": "", "there": there, "here": here}
        if to not in self.placed:
            return turn, at, {}
        own, its, on = self.placed[to]
        held, base, sky = self.place(own, its, on)
        if sky:
            return turn, at, {"sky": sky["sky"], "to": self.names[to]["name"], "there": there, "here": here}
        marks = self._marks(own, its)
        if there not in marks:
            return turn, at, {}
        turn, at = held @ marks[there][0], base + held @ marks[there][1]
        if here in (mine := self._marks(what, kind) if here else {}):
            turn = turn @ mine[here][0].T
            at = at - turn @ mine[here][1]
        return turn, at, {}


def things(kit: H3EKArchive, root, shift: np.ndarray) -> list[dict[str, Any]]:
    """Everything that is set down in a level, with what a match has to know about it."""
    out = []
    names, folders, hold = root["object names"], root["editor folders"], _Hold(kit, root)
    for kind, palette in PLACED.items():
        if kind not in root.keys():
            continue
        refs = [_ref(row) for row in root[palette]]
        for row in root[kind]:
            number = row["type"]
            if not 0 <= number < len(refs) or refs[number] is None:
                continue
            what, data = refs[number], row["object data"]
            if what.path.startswith(FORGED):
                continue
            turn, at, hung = hold.place(what.path, KINDS[kind], data)
            place = space.points(at)[0] + shift
            one: dict[str, Any] = {"what": f"{what.path}", "kind": kind, "at": [round(float(v), 4) for v in place], "turn": levels.quaternion(turn)}
            if hung:
                one["hung"] = hung
            if data["scale"]:
                one["size"] = round(data["scale"], 4)
            if "permutation data" in row.keys() and row["permutation data"]["variant name"]:
                one["variant"] = row["permutation data"]["variant name"]
            # What the scripts of a level call it, and whether it is only there once they say so.
            if 0 <= row["name"] < len(names):
                one["name"] = names[row["name"]]["name"]
            if data["placement flags"] & 1:
                one["waits"] = True
            if 0 <= data["editor folder"] < len(folders):
                one["folder"] = folders[data["editor folder"]]["name"]
            if "device data" in row.keys():
                how = row["device data"]
                one |= {k: how[f"{k} group"] for k in ("power", "position") if how[f"{k} group"] >= 0}
                as_set = [w for i, w in enumerate(("open", "off", "once")) if how["flags"] & 1 << i]
                if "machine data" in row.keys() and row["machine data"]["flags"] & 1:
                    as_set.append("told")
                if as_set:
                    one["device"] = as_set
            if "multiplayer data" in row.keys():
                m = row["multiplayer data"]
                rules = {"games": m["game engine flags"], "even": m["game engine symmetric placement"], "team": m["owner team"], "order": m["spawn order"],
                         "least": m["quota minimum"], "most": m["quota maximum"], "every": m["spawn time"], "gone": m["abandonment time"],
                         "channel": m["teleporter channel"], "shape": m["boundary shape"] if "boundary shape" in m.keys() else 0,
                         "wide": round(m["boundary width or radius"] * space.WU_TO_BLOCKS, 3), "long": round(m["boundary box length"] * space.WU_TO_BLOCKS, 3),
                         "up": round(m["boundary positive height"] * space.WU_TO_BLOCKS, 3), "down": round(m["boundary negative height"] * space.WU_TO_BLOCKS, 3)}
                one |= {k: v for k, v in rules.items() if v}
            out.append(one)
    return out


def export(kit: H3EKArchive, out: Path, name: str, materials, say=lambda *_: None, shaders=None) -> tuple[dict[str, Any], set[str]]:
    """Writes one map; what stands in it, and the pictures it wants."""
    title, path, *room = (MAPS | ROOMS)[name]
    part = room[0] if room else 0
    level = Level(kit, path, part)
    root = level.scenario
    if name in (wreck.ROOM, deck.ROOM):
        level.shut = wreck.shut
    if room:
        middle, reach = space.points(room[1])[0], np.abs(space.vectors([list(room[2])])[0]) * space.WU_TO_BLOCKS
        low, high = middle - reach, middle + reach
        starts = [f for f in root["cutscene flags"] if f["name"].startswith(room[3])] if isinstance(room[3], str) else [{"position": p, "facing": (0.0,)} for p in room[3]]
        spots = np.array([space.points(f["position"])[0] for f in starts])
    else:
        spots = np.array([t["at"] for t in things(kit, root, np.zeros(3))])
        low, high = np.percentile(spots, 1, axis=0) - (45, 24, 45), np.percentile(spots, 99, axis=0) + (45, 40, 45)
        middle = (low + high) / 2
    shift = np.array([-round(middle[0]), 64 - math.floor(np.percentile(spots[:, 1], 2)), -round(middle[2])], float)
    low, high = np.floor(low + shift).astype(int), np.ceil(high + shift).astype(int)
    pieces, solids = list(level.pieces()), level.solids()
    if name == deck.ROOM:
        pieces, solids = deck.add(pieces, solids, [str(i["name"]) for i in level.root["instanced geometry instances"]], shift)
        low, high = (v.astype(int) for v in deck.reaches(low, high))
    names = [m["render method"] for m in root_materials(level)]
    looks = [materials(n.group, n.path) if n else None for n in names]
    build = masonry.Masonry(pieces, solids, [(n.group, n.path) if n else None for n in names], [_opaque(n, l) for n, l in zip(names, looks)],
                            spots, shift, low, high, say, [False] * len(solids) if name in WHOLE else None)
    folder = out / "maps"
    folder.mkdir(parents=True, exist_ok=True)
    signs = marks.Marks(kit, shaders, root, build.shift) if shaders is not None else None
    pages = level.pages()
    look, pictures = level.look(materials, build, pieces, pages, signs)
    files.put(folder / f"{name}.look", look)
    files.put(folder / f"{name}.ground", level.ground(build, solids))
    plants, worn = greenery.write(greenery.Sown(kit, path, root), build, pages)
    files.put(folder / f"{name}.green", plants)
    pictures |= worn
    cubes = np.array([space.points(c["cubemap position"])[0] for c in root["cubemaps"]]).reshape(-1, 3)
    if room:
        cubes = cubes[~solids[0].holds(cubes + build.shift, build.shift)]
    taken = mirrors.write(kit, root["structure bsps"][part]["cubemap bitmap group reference"], cubes, build.shift, build.low, build.size)
    if taken is not None:
        files.put(folder / f"{name}.mirror", taken)
    glow = build.light(pages).astype("<f2")
    header = {"low": build.low.tolist(), "size": [glow.shape[2], glow.shape[0], glow.shape[1]], "step": masonry.STRIDE}
    text = json.dumps(header, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    files.put(folder / f"{name}.light", b"HLT2" + struct.pack("<I", len(text)) + text + packed.rows(packed.coarse(glow.reshape(-1, 16).view("<u2"), 3)))
    text = {"title": title, "level": path, "shift": build.shift.tolist(), "things": things(kit, root, build.shift), **climate(kit, root, build.shift),
            "noises": air.noises(kit, root, build.shift), "airs": air.places(root, level.root, build.shift, build.low, build.size, part)}
    if room:
        own = belongs(name)
        inside = lambda at: own(np.array(at) - build.shift)
        text |= weather(kit, root, part, build.shift) | {"falls": [f for f in text["falls"] if inside([(a + b) / 2 for a, b in zip(f[:3], f[3:])])],
                "things": [t for t in text["things"] if "hung" not in t and "waits" not in t and inside(t["at"])], "noises": [n for n in text["noises"] if inside(n[1:4])],
                "starts": [[round(float(v), 3) for v in space.points(f["position"])[0] + build.shift] + [_yaw(f["facing"][0])] for f in starts]}
    files.put(folder / f"{name}.json", json.dumps(text, separators=(",", ":")))
    return text, pictures


def pictures(out: Path, name: str) -> set[str]:
    """The pictures a map that has been written takes."""
    with open(out / "maps" / f"{name}.look", "rb") as file:
        length = struct.unpack("<4sI", file.read(8))[1]
        looks = json.loads(file.read(length))["materials"]
    with open(out / "maps" / f"{name}.green", "rb") as file:
        length = struct.unpack("<4sI", file.read(8))[1]
        plants = json.loads(file.read(length))["sets"]
    mist = json.loads((out / "maps" / f"{name}.json").read_text()).get("mist")
    return {m["tex"] for look in looks if look for m in look["maps"].values()} | {s["tex"] for s in plants} | ({mist["tex"]} if mist else set())


def root_materials(level: Level):
    return level.root["materials"]


def _opaque(shader, look) -> bool:
    """Whether a material is a wall one cannot see through."""
    if not shader or any(u in shader.path for u in UNSEEN):
        return False
    if shader.group == "rmtr":
        return True
    options = (look or {}).get("opt", {})
    return shader.group == "rmsh" and options.get("blend_mode", "opaque") == "opaque" and options.get("alpha_test", "none") == "none"


def building(kit: H3EKArchive, out: Path, materials) -> set[str]:
    """Writes how each block one can build with looks (``maps/blocks.json``); returns the pictures that takes."""
    rows = []
    for row in masonry.Blocks().rows:
        soil = row.get("soil")
        look = materials("rmsh" if soil is None else "rmtr", row["look"])
        if soil is not None:
            # One of the soils a level's ground is mixed from, as a wall would wear it.
            maps = {to: look["maps"][f"{at}_m_{soil}"] for to, at in (("base_map", "base_map"), ("detail_map", "detail_map"), ("bump_map", "bump_map"))
                    if f"{at}_m_{soil}" in look["maps"]}
            look = {"shader": look["shader"], "group": "rmsh", "opt": {"albedo": "default", "bump_mapping": "standard", "alpha_test": "none",
                    "material_model": "diffuse_only", "environment_mapping": "none", "self_illumination": "off", "blend_mode": "opaque"},
                    "maps": maps, "vals": {"albedo_color": [1.0, 1.0, 1.0], "diffuse_coefficient": 1.0}, "anim": [], "layer": look["layer"]}
        if "dim" in row:  # made for dark places, and here it lies under the sun
            look["vals"]["albedo_color"] = [round(c * d, 5) for c, d in zip(look["vals"].get("albedo_color", [1.0] * 3), row["dim"])]
        rows.append({"name": row["name"], "spread": row["spread"], "material": look})
    (out / "maps").mkdir(parents=True, exist_ok=True)
    files.put(out / "maps" / "blocks.json", json.dumps(rows, separators=(",", ":")))
    return {m["tex"] for r in rows for m in r["material"]["maps"].values()}


#: Lists of the scenario -> what kind of thing the kit calls what is in them.
KINDS = {"scenery": "scenery", "crates": "crate", "machines": "device_machine", "controls": "device_control", "vehicles": "vehicle",
         "weapons": "weapon", "equipment": "equipment", "effect scenery": "effect_scenery"}
#: What only marks a place for a match and is never seen.
MARKS = ("spawn_point", "respawn_zone", "respawn_point", "_goal_area", "_return_area", "_destination_static", "koth_hill_static", "territory_static")


def belongs(name: str):
    """What tells whether a place in a level, before it is moved, is in a map: all of it is, but for rooms."""
    if name not in ROOMS:
        return lambda at: True
    middle, reach = space.points(ROOMS[name][3])[0], np.abs(space.vectors([list(ROOMS[name][4])])[0]) * space.WU_TO_BLOCKS
    return lambda at: bool((np.abs(np.array(at) - middle) < reach).all())


def entries(kit: H3EKArchive, names=None) -> dict[str, tuple[str, str, str]]:
    """Everything that stands about in the maps or hangs over them, for ``library.describe``; or in some of them."""
    out = {}
    for name, (_title, path, *more) in (MAPS | ROOMS | LEVELS).items():
        if names is not None and name not in names:
            continue
        root, own = TagFile(kit.read(f"tags/{path}.scenario")).root, belongs(name)
        for sky in root["skies"]:
            if name not in ROOMS or sky["active on bsps"] >> more[0] & 1:
                out[f"map:{sky['sky'].path}"] = (sky["sky"].path, "scenery", "")
        for one in things(kit, root, np.zeros(3)):
            if own(one["at"]) and not any(m in one["what"] for m in MARKS):
                out[f"map:{one['what']}"] = (one["what"], KINDS[one["kind"]], "")
    return out


def climate(kit: H3EKArchive, root, shift: np.ndarray) -> dict[str, Any]:
    """The air of a level in the game's units, how its camera takes light in, its sky and where one dies."""
    out: dict[str, Any] = {"sky": f"map:{root['skies'][0]['sky'].path}" if len(root["skies"]) else ""}
    where = root["atmospheric"]
    if where:
        rows = list(TagFile(kit.read(f"tags/{where.path}.sky_atm_parameters")).root["atmosphere settings"])
        # The clusters name none, so all of it, the dome too, lies in the first: the kit's own pictures of the level show the same.
        out["air"] = out["dome"] = _air(rows[0], shift)
        whole, first = TagFile(kit.read(f"tags/{where.path}.sky_atm_parameters")).root, rows[0]
        if first["Flags"] & 4 and whole["Fog Bitmap"] and first["Sheet density"] > 0:
            # Mist in patches: sheets of it one behind the other, thinning out above a height.
            big = space.WU_TO_BLOCKS
            blows = space.vectors([list(first["Wind direction"])])[0]
            full, half = first["Full intensity height"], first["Half intensity height"]
            out["mist"] = {"tex": whole["Fog Bitmap"].path, "repeat": whole["Texture repeat rate"] * big, "apart": whole["Distance between sheets"] * big,
                           "fade": whole["Depth fade factor"] / big, "dense": round(first["Sheet density"] * out["air"]["thick"][1] * big, 4),
                           "full": round(full * big + float(shift[1]), 3), "thins": round(math.log(2) / max(half - full, 0.01) / big, 5),
                           "wind": _short(blows * big)}
    where = root["camera effects"]
    if where:
        eye = TagFile(kit.read(f"tags/{where.path}.camera_fx_settings")).root
        first = eye[next(iter(eye.keys()))]
        out["eye"] = {"least": _number(first, "minimum"), "most": _number(first, "maximum"), "aim": _number(first, "auto-exposure screen brightness")}
    falls = []
    for box in root["trigger volumes"]:
        if not box["name"].startswith("kill"):
            continue
        ahead, up = np.array(box["forward"]), np.array(box["up"])
        axes = np.stack([ahead, np.cross(up, ahead), up], 1)
        corners = np.array([np.array(box["position"]) + axes @ (np.array(box["extents"]) * (i & 1, i >> 1 & 1, i >> 2)) for i in range(8)])
        placed = space.points(corners) + shift
        falls.append([round(float(v), 2) for v in (*placed.min(0), *placed.max(0))])
    out["falls"] = falls
    return out


def weather(kit: H3EKArchive, scenario, number: int, shift: np.ndarray) -> dict[str, Any]:
    """The sky over a section, its air and how its camera takes light in."""
    out: dict[str, Any] = {}
    for sky in scenario["skies"]:
        if sky["active on bsps"] >> number & 1:
            out["sky"] = f"map:{sky['sky'].path}"
    near = scenario["scenario cluster data"][number]
    kinds = [r["type"] for r in near["atmospheric properties"]]
    palette = scenario["atmosphere"]
    kind = max(set(kinds), key=kinds.count) if kinds else -1
    if 0 <= kind < len(palette):
        rows = TagFile(kit.read(f"tags/{scenario['atmospheric'].path}.sky_atm_parameters")).root["atmosphere settings"]
        which = palette[kind]["Atmosphere Setting Index"]
        if 0 <= which < len(rows):
            out["air"] = out["dome"] = _air(rows[which], shift)
    kinds = [r["type"] for r in near["camera fx properties"]]
    palette = scenario["camera fx palette"]
    kind = max(set(kinds), key=kinds.count) if kinds else -1
    ref = palette[kind]["cluster camera_fx tag"] if 0 <= kind < len(palette) else None
    ref = ref or scenario["camera effects"]
    if ref:
        eye = TagFile(kit.read(f"tags/{ref.path}.camera_fx_settings")).root
        first = eye[next(iter(eye.keys()))]
        out["eye"] = {"least": _number(first, "minimum"), "most": _number(first, "maximum"), "aim": _number(first, "auto-exposure screen brightness")}
    return out


def _yaw(facing: float) -> float:
    """Which way Halo's angle looks, in the game's degrees."""
    return round((360.0 - float(np.degrees(facing))) % 360.0 - 180.0, 1)


def _number(row, name: str) -> float:
    for k in row.keys():
        if k.split("[")[0].strip() == name:
            return round(float(row[k]), 6)
    return 0.0


# What a clear sky and dust do to light, for the wave lengths of red, green and blue: the usual textbook figures.
_WAVES = np.array([650e-9, 570e-9, 475e-9])


def _air(row, shift: np.ndarray) -> dict[str, Any]:
    n, many, pn = 1.0003, 2.545e25, 0.035
    thin = 8 * math.pi ** 3 * (n * n - 1) ** 2 * (6 + 3 * pn) / (3 * many * _WAVES ** 4 * (6 - 7 * pn))
    dust = (0.6544 * 2 - 0.6510) * 1e-16
    thick = 0.434 * dust * math.pi * (2 * math.pi / _WAVES) ** 2 * np.array([0.685, 0.679, 0.67])
    grey = row["De-saturation"]
    # Bungie's numbers go with their own units; the thousand for thin air is what makes their far mountains fade as they do.
    thin, thick = thin * 1000 * row["Rayleigh Multiplier"], thick * row["Mie Multiplier"]
    thin, thick = (v + (v.mean() - v) * grey for v in (thin, thick))
    pitch, heading = math.radians(row["Pitch [0 to 90]"]), math.radians(row["Heading [0 to 360]"])
    sun = space.vectors(np.array([[math.cos(pitch) * math.cos(heading), math.cos(pitch) * math.sin(heading), math.sin(pitch)]]))[0]
    big = space.WU_TO_BLOCKS
    return {"sun": _short(sun), "colour": _short(np.array(row["Color"]) * row["Intensity"]), "thin": _short(thin / big, 9), "thick": _short(thick / big, 9),
            "thin_height": row["Rayleign Height Scale"] * big, "thick_height": row["Mie Height Scale"] * big, "forward": row["Sun Phase Function"],
            "sea": round(row["Sea Level"] * big + float(shift[1]), 3), "from": row["Distance Bias"] * big, "most": _number(row, "Max Fog Thickness") * big or 1.0e6}


def _short(v, digits: int = 5) -> list[float]:
    return [round(float(x), digits) for x in v]
