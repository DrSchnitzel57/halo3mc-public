"""What lies under the rooms of the wreck: the corridor goes on behind its corner, bent down into the dark, to a hall with the reactors.

None of it is in Halo. It is put together from the level's own pieces, which Bungie made to be put together: lengths of its corridor one after the other,
each leaning a little more, and the cryo room once more without what belongs to the sleepers. So it looks and sounds like the rest of the ship, and
whoever walks there walks on the same floor. ``maps.export`` takes it in when it makes the map :data:`ROOM`; the rooms the films play in stay as they are.
"""
from __future__ import annotations

import json
import struct
from pathlib import Path
from typing import Any, NamedTuple

import numpy as np

from converter.h3ek import files, masonry, models, space

#: How far one of the corridor's lengths goes, and where the one that is taken begins, on the floor in its middle; it runs along x.
LENGTH = 6.096
FROM = np.array([-12.04, 65.36, -39.948])


class Way(NamedTuple):
    """A way that leaves the corridor through its wall."""
    about: np.ndarray  #: on the floor, in the middle of the corridor or of its turn
    off: float  #: where it goes from there, in degrees from x towards -z
    wall: float  #: how far off the wall is, where it begins
    leans: tuple  #: how each length leans: down, to the side, and about itself, in degrees

    @property
    def ahead(self) -> np.ndarray:
        return np.array([np.cos(np.radians(self.off)), 0.0, -np.sin(np.radians(self.off))])

    def turn(self, down: float, aside: float, about: float) -> np.ndarray:
        """From along x to along it, leaning."""
        def about_axis(axis: int, degrees: float) -> np.ndarray:
            a, m = np.radians(degrees), np.eye(3)
            i, j = (axis + 1) % 3, (axis + 2) % 3
            m[i, i] = m[j, j] = np.cos(a)
            m[i, j], m[j, i] = -np.sin(a), np.sin(a)
            return m
        return about_axis(1, self.off + aside) @ about_axis(2, -down) @ about_axis(0, about)

    def lengths(self) -> tuple[list[tuple[np.ndarray, np.ndarray]], np.ndarray]:
        """How each length is turned and where its beginning comes to be, and where the last one ends."""
        at, out = self.about + self.ahead * self.wall, []
        for lean in self.leans:
            turn = self.turn(*lean)
            out.append((turn, at.copy()))
            at = at + turn @ np.array([LENGTH - 0.1, 0.0, 0.0])
        return out, at

    def opens(self, c: np.ndarray) -> bool:
        """Whether a place lies where the wall has to go."""
        far = c - self.about
        return bool(self.wall - 1.95 < far @ self.ahead < self.wall + 2.5 and abs(far @ np.array([self.ahead[2], 0.0, -self.ahead[0]])) < WIDE)


#: To the reactors: straight on from the corridor's turn. To the top of the ship: out of the side of its second half. ``story/Deck`` knows both.
DOWN = Way(np.array([0.35, 65.36, -35.4]), 45.0, 7.35, ((7.0, 0.0, 2.0), (16.0, 1.5, -3.0), (25.0, -2.5, 3.0), (26.0, 1.0, -2.0), (17.0, 1.0, 2.0), (6.0, -1.0, 0.0)))
UP = Way(np.array([4.775, 65.36, -9.47]), 0.0, 4.1, ((-9.0, 0.0, -2.0), (-20.0, -1.5, 2.0), (-30.0, 2.0, -3.0), (-32.0, -1.0, 2.0), (-24.0, 1.5, -2.0), (-9.0, -1.0, 1.0), (-2.0, 0.0, 0.0)))
#: Half as wide as the openings are, and from where to where up.
WIDE, HIGH = 4.15, (65.42, 69.3)
#: The door of the cryo room, where the corridor meets it, and how far back from there the room begins.
DOOR, BEYOND = np.array([4.45, 65.36, 13.35]), 13.15
#: What of the cryo room comes along.
KEPT = ("cryo_girder", "cryo_mech", "cryo_pipes", "cryo_track", "cryo_steps", "hall_door_frame")
#: How much of the light there is further up.
DIM = 0.4
ROOM, HOME = "wreck", "halo3mc/deck"
COIL, REACTOR = "objects/gear/human/military/fusion_coil/fusion_coil", f"{HOME}/reactor"
#: What a match is about sometimes, on the ground and in his hands.
BOMB, HELD = "objects/weapons/multiplayer/assault_bomb/assault_bomb", "objects/weapons/multiplayer/assault_bomb/fp_assault_bomb/fp_assault_bomb"
#: What stands about down there, and on the hull.
STANDS = {n.rsplit("/", 1)[-1]: n for n in (
    COIL, "objects/gear/human/industrial/generator_heavy_kettle/generator_heavy_kettle", "objects/gear/human/industrial/generator_heavy_grill/generator_heavy_grill",
    "objects/gear/human/industrial/h_server/h_server", "objects/gear/human/military/case/case", "objects/gear/human/industrial/toolbox_large/toolbox_large",
    "objects/gear/human/military/crate_h_gun_rack_1/crate_h_gun_rack_1", "objects/gear/human/military/crate_packing/crate_packing",
    "objects/gear/human/military/antennae_mast/antennae_mast")}
#: What shuts both ways until the story needs them, and how much smaller it is than where Halo has it: as high as the corridor.
DOOR_OF, DOOR_SIZE = "objects/levels/dlc/spacecamp/spacecamp_door_large/spacecamp_door_large", 0.69
#: Lamps of our own.
LIGHTS = {"ember": {"reach": 12.0, "wide": 1.0, "high": 1.0, "fov": 60.0, "color": [1.0, 0.42, 0.13], "bright": 1.5, "soft": 0.5},
          "cell": {"reach": 5.0, "wide": 1.0, "high": 1.0, "fov": 60.0, "color": [0.35, 0.95, 0.75], "bright": 3.0, "soft": 0.4}}
#: What is heard and seen of it all: the doors, and the antenna when it gets its power.
PLAYED = (("sound", "sound/device_machines/doors_lifts/spacecamp_door_large/spacecamp_door_large"), ("sound", "sound/device_machines/terminals/activation"),
          ("sound", "sound/device_machines/zanzibar_main_crane/main_crane_activate"), ("effect", "levels/solo/010_jungle/fx/sparks/sparks_medium/sparks_medium"))
#: How much larger a reactor is than what blows up everywhere in Halo.
TALL = 2.3


def reaches(low: np.ndarray, high: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """The box of the level, large enough for this too."""
    far = [DOWN.lengths()[1] + DOWN.turn(0.0, 0.0, 0.0) @ np.array([x, y, z]) for x in (0.0, 32.0) for y in (-3.0, 8.0) for z in (-16.0, 16.0)]
    far += [UP.lengths()[1] + np.array([1.0, y, z]) for y in (-3.0, 6.0) for z in (-6.0, 6.0)]
    return np.minimum(low, np.floor(np.min(far, axis=0))), np.maximum(high, np.ceil(np.max(far, axis=0)))


def _in_blocks(points: np.ndarray, turn: np.ndarray, pivot: np.ndarray, to: np.ndarray) -> np.ndarray:
    return (points - pivot) @ turn.T + to


def _moved(piece: masonry.Piece, turn: np.ndarray, pivot: np.ndarray, to: np.ndarray, number: int) -> masonry.Piece:
    v = piece.vertices.copy()
    v["position"] = _in_blocks(v["position"].astype(float), turn, pivot, to)
    for field, most in (("normal", 32767), ("tangent", 32767), ("light", 127)):
        v[field][:, :3] = np.rint(np.clip(v[field][:, :3].astype(float) @ turn.T, -most, most))
    terms = piece.terms * DIM if piece.terms is not None else None
    return piece._replace(vertices=v, terms=terms, instance=number)


def _solid(solid: masonry.Solid, turn: np.ndarray, pivot: np.ndarray, to: np.ndarray, faces=None) -> masonry.Solid:
    """The same move in Halo's own measure. Places here are blocks from where the level has its beginning, unshifted."""
    basis = space.points(np.eye(3)) - space.points(np.zeros((1, 3)))
    there = basis.T @ np.eye(3)
    m = np.linalg.inv(there) @ turn @ there
    place = np.linalg.inv(there) @ (to - turn @ pivot)
    old = np.eye(3) if solid.matrix is None else solid.matrix
    at = np.zeros(3) if solid.place is None else solid.place
    return solid._replace(matrix=m @ old, place=m @ at + place, faces=solid.faces if faces is None else faces)


def _sleeve(like: masonry.Piece, turn: np.ndarray, to: np.ndarray, begins: float, number: int) -> masonry.Piece:
    """Four dark walls around a length, so that nobody looks out where two of them gape. :param like: whose material it is made of; :param number: of something solid"""
    corners = [(y, z) for y, z in ((-0.7, -5.0), (-0.7, 5.0), (4.7, 5.0), (4.7, -5.0))]
    v, index = np.zeros(16, like.vertices.dtype), []
    for side in range(4):
        (y0, z0), (y1, z1) = corners[side], corners[(side + 1) % 4]
        normal = turn @ np.array([0.0, -(y0 + y1) / 2 + 2.0, -(z0 + z1) / 2])
        normal /= np.linalg.norm(normal)
        for n, (x, y, z) in enumerate(((begins, y0, z0), (LENGTH + 0.7, y0, z0), (LENGTH + 0.7, y1, z1), (begins, y1, z1))):
            one = v[side * 4 + n]
            one["position"], one["uv"] = turn @ np.array([x, y, z]) + to, (x / 4.0, n // 2)
            one["normal"][:3], one["tangent"][:3] = np.rint(normal * 32767), np.rint(turn @ np.array([1.0, 0.0, 0.0]) * 32767)
        index += [(side * 4, side * 4 + 1, side * 4 + 2), (side * 4, side * 4 + 2, side * 4 + 3), (side * 4 + 2, side * 4 + 1, side * 4), (side * 4 + 3, side * 4 + 2, side * 4)]
    part = {**like.parts[0], "start": 0, "count": len(index) * 3}
    terms = np.tile((like.terms if like.terms is not None else np.zeros((1, 16)))[:1] * 0.1, (16, 1))
    return like._replace(instance=number, vertices=v, places=None, terms=terms, indices=np.array(index).reshape(-1).astype(like.indices.dtype), parts=[part])


def _without(piece: masonry.Piece, gone: np.ndarray) -> masonry.Piece:
    """A piece that lacks some of its triangles."""
    tri = piece.indices.reshape(-1, 3)
    parts, kept, at = [], [], 0
    for part in piece.parts:
        some = np.arange(part["start"] // 3, (part["start"] + part["count"]) // 3)
        some = some[~gone[some]]
        parts.append({**part, "start": at, "count": len(some) * 3})
        kept.append(tri[some])
        at += len(some) * 3
    return piece._replace(indices=np.concatenate(kept).reshape(-1), parts=parts)


def _faces(solid: masonry.Solid, shift: np.ndarray, test) -> list:
    """Those of its faces that pass. :param test: takes all corners of one, in the level"""
    p = solid.points if solid.matrix is None else solid.points @ solid.matrix.T + solid.place
    p = space.points(p) + shift
    return [f for f in solid.faces if test(p[list(f[0])])]


def add(pieces: list[masonry.Piece], solids: list[masonry.Solid], names: list[str], shift: np.ndarray) -> tuple[list[masonry.Piece], list[masonry.Solid]]:
    """The level with all of it. :param names: of the things set down in it, in the order of ``solids`` after the first"""
    pieces, solids = list(pieces), list(solids)
    level = next(i for i, p in enumerate(pieces) if p.instance < 0)
    middle = {p.instance: (p.vertices["position"].min(0) + p.vertices["position"].max(0)) / 2 + shift for p in pieces if p.instance >= 0}
    of = {p.instance: p for p in pieces if p.instance >= 0}

    def copy(number: int, turn: np.ndarray, pivot: np.ndarray, to: np.ndarray) -> None:
        pieces.append(_moved(of[number], turn, pivot - shift, to - shift, len(solids) - 1))
        solids.append(_solid(solids[number + 1], turn, pivot - shift, to - shift))

    length = [n for n, c in middle.items() if FROM[0] - 0.2 < c[0] < FROM[0] + LENGTH - 0.2 and c[2] < -35.0 and not names[n].lstrip("?_").startswith("cryo")]
    ring = min((n for n in length if "girder" in names[n]), key=lambda n: middle[n][0])
    turns = DOWN.lengths()[0] + UP.lengths()[0]
    for turn, at in turns:
        for n in length:
            copy(n, turn, FROM, at)
    for way in (DOWN, UP):
        copy(ring, way.turn(0.0, 0.0, 0.0), FROM, way.lengths()[1])
    end = DOWN.lengths()[1]
    # Its floor and ceiling are the shell of the whole level up there, and have to be made here.
    stuff = next(f[1] for f in solids[0].faces)
    for turn, at in turns:
        box = np.array([(x, y, z) for y in (-0.16, 4.02) for x, z in ((-0.1, -4.4), (-0.1, 4.4), (LENGTH + 0.1, 4.4), (LENGTH + 0.1, -4.4))])
        solids.append(masonry.Solid(np.zeros((0, 4)), np.zeros(0, np.int64), space.unpoints(box @ turn.T + at - shift), [((0, 1, 2, 3), stuff, 0), ((7, 6, 5, 4), stuff, 0)]))
    for way in (DOWN, UP):
        for n, (turn, at) in enumerate(way.lengths()[0]):
            pieces.append(_sleeve(pieces[level], turn, at - shift, -2.2 if n == 0 else -0.7, len(solids) - 2))

    about = DOWN.turn(0.0, 0.0, 0.0) @ np.array([[0.0, 0.0, 1.0], [0.0, 1.0, 0.0], [-1.0, 0.0, 0.0]])  # its door looks at the corridor that comes down
    for n in [n for n, c in middle.items() if c[2] > BEYOND and any(k in names[n] for k in KEPT)]:
        copy(n, about, DOOR, end)
    shell = pieces[level]
    tri = shell.vertices["position"][shell.indices.reshape(-1, 3).astype(int)] + shift
    pieces.append(_moved(_without(shell, ~(tri[:, :, 2] > BEYOND).all(1)), about, DOOR - shift, end - shift, len(solids) - 1))
    solids.append(_solid(solids[0], about, DOOR - shift, end - shift, _faces(solids[0], shift, lambda p: (p[:, 2] > BEYOND).all())))

    # The walls give way.
    def behind(p: np.ndarray) -> bool:
        """The shell of the level around the corridor; the walls before it are things of their own."""
        return bool((p[:, 2] < -44.3).all() or (np.abs(p[:, 0] - 9.35) < 0.2).all() and (p[:, 2] < 13.6).all())

    for way in (DOWN, UP):
        def torn(corners: np.ndarray) -> bool:
            c = corners.mean(0)
            return way.opens(c) and HIGH[0] < c[1] < HIGH[1]

        for i, piece in enumerate(pieces):
            n = piece.instance
            if not 0 <= n < len(names) or not any(k in names[n] for k in ("hallway", "pipe")) or np.linalg.norm((middle[n] - way.about)[[0, 2]]) > way.wall + 12.0:
                continue
            corners = piece.vertices["position"][piece.indices.reshape(-1, 3).astype(int)] + shift
            if "railing" in names[n]:
                gone = np.full(len(corners), way.opens(middle[n]))
            elif "girder" in names[n] and abs((middle[n] - way.about) @ np.array([way.ahead[2], 0.0, -way.ahead[0]])) < 2.5 and way is UP:
                # A rib that would stand in the way goes as far as the middle of the ceiling.
                gone = np.array([(c.mean(0) - way.about) @ way.ahead > 0.3 and c.mean(0)[1] > HIGH[0] for c in corners])
            else:
                gone = np.array([torn(c) for c in corners])
            if gone.any():
                pieces[i] = _without(piece, gone)
                whole = gone.all()
                solids[n + 1] = solids[n + 1]._replace(faces=[] if whole else _faces(solids[n + 1], shift, lambda p: not torn(p)))
    pieces[level] = _without(shell, np.array([behind(t) for t in tri]))
    solids[0] = solids[0]._replace(faces=_faces(solids[0], shift, lambda p: not behind(p)))
    return [p for p in pieces if len(p.indices)], solids


def _solid_file(out: Path, path: str, node: str, points: np.ndarray) -> None:
    files.put(out / "hulls" / f"{path}.json", json.dumps({
        "schema": 1, "id": f"film:{path}", "source": path, "lift": 0.0, "bounds": [points.min(0).round(4).tolist(), points.max(0).round(4).tolist()],
        "parts": [{"node": node, "name": node, "region": "", "permutation": "", "material": "hard_metal_thick", "zone": "solid", "points": points.round(4).tolist()}]},
        separators=(",", ":")))


def entries() -> dict[str, tuple[str, str, str]]:
    """What stands there, for ``library.describe``."""
    return {f"film:{path}": (path, "crate", "") for path in STANDS.values()} | {f"film:{DOOR_OF}": (DOOR_OF, "device_machine", "")}


def _resized(out: Path, path: str, coil: tuple, size: float, turn: np.ndarray, to: np.ndarray, like: dict[str, Any] | None = None) -> np.ndarray:
    """Writes a fusion coil, or anything else, of another size. :param to: where its middle comes to be, if ``like`` is there: the model whose bones and markers it has"""
    head, v, index = coil
    v, p = v.copy(), v["position"].astype(float)
    middle = (p.min(0) + p.max(0)) / 2 if like else np.zeros(3)
    v["position"] = (p - middle) * size @ turn.T + to
    for field, most in (("normal", 32767), ("tangent", 32767), ("light", 127)):
        v[field][:, :3] = np.rint(np.clip(v[field][:, :3].astype(float) @ turn.T, -most, most))
    meshes = []
    for mesh in head["meshes"]:
        own = v["position"][mesh["vertex"]:mesh["vertex"] + mesh["vertices"]]
        meshes.append({**mesh, "box": [round(float(c), 4) for c in (*own.min(0), *own.max(0))]})
    bones = like or {"nodes": [{**n, "t": [float(c) * size for c in n["t"]]} for n in head["nodes"]], "markers": []}
    text = json.dumps({**head, "name": path.rsplit("/", 1)[-1], "nodes": bones["nodes"], "markers": bones["markers"], "meshes": meshes}, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    files.put(out / "models" / f"{path}.hkm", models.MAGIC + struct.pack("<3I", len(text), len(v), len(index)) + text + v.tobytes() + np.asarray(index).tobytes())
    return v["position"]


def cell(out: Path, objects: dict[str, Any], bomb: dict[str, Any]) -> None:
    """What he carries to the top of the ship: a coil as large as one can hold, and held as the bomb of a match is. :param bomb: how that is described"""
    coil = models.read((out / "models" / f"{COIL}.hkm").read_bytes())
    lies = np.array([[0.0, 1.0, 0.0], [-1.0, 0.0, 0.0], [0.0, 0.0, 1.0]])
    for path, size, turn, like in ((f"{HOME}/cell", 0.5, np.eye(3), BOMB), (f"{HOME}/fp_cell", 0.26, lies, HELD)):
        head, v, _ = models.read((out / "models" / f"{like}.hkm").read_bytes())
        middle = (v["position"].min(0) + v["position"].max(0)) / 2
        core = {"name": "core", "node": 0, "t": [round(float(c), 5) for c in middle], "r": [0.0, 0.0, 0.0, 1.0]}
        _resized(out, path, coil, size, turn, middle, {"nodes": head["nodes"], "markers": [*head["markers"], core]})
    shines = [["light", f"{HOME}/cell", "core", "", ""]]
    here = {k: v for k, v in bomb.items() if k not in ("colours", "functions", "attachments")}
    here |= {"object": f"{HOME}/cell", "model": f"{HOME}/cell", "whole": {"default": "default"}, "variants": [], "default": "", "attachments": shines,
             "first_person": {k: f"{HOME}/fp_cell" for k in bomb["first_person"]}}
    objects["objects"][f"{HOME}/cell.weapon"] = here
    objects["objects"][f"{HOME}/cell.scenery"] = {**objects["objects"][f"{REACTOR}.scenery"], "object": f"{HOME}/cell", "model": f"{HOME}/cell", "attachments": shines}
    objects["ids"][f"film:{HOME}/cell"] = {"object": f"{HOME}/cell.scenery", "variant": ""}
    objects["ids"]["power_cell"] = {"object": f"{HOME}/cell.weapon", "variant": ""}


def write(out: Path, objects: dict[str, Any]) -> None:
    """The reactor, which is a fusion coil taller than he is, the doors, and the lamps. :param objects: ``objects.json``, which learns what it is"""
    for name, light in LIGHTS.items():
        files.put(out / "effects" / "halo3mc" / "deck" / f"{name}.light.json", json.dumps(light, separators=(",", ":")))
    door = models.read((out / "models" / f"{DOOR_OF}.hkm").read_bytes())
    p = door[1]["position"].astype(float)
    v = _resized(out, f"{HOME}/door", door, DOOR_SIZE, np.eye(3), -DOOR_SIZE * np.array([(p[:, 0].min() + p[:, 0].max()) / 2, p[:, 1].min(), (p[:, 2].min() + p[:, 2].max()) / 2]))
    _solid_file(out, f"{HOME}/door", door[0]["nodes"][0]["name"], np.array([(x, y, z) for x in (v[:, 0].min(), v[:, 0].max()) for y in (v[:, 1].min(), v[:, 1].max()) for z in (v[:, 2].min(), v[:, 2].max())]))
    objects["ids"][f"film:{HOME}/door"] = {"object": f"{HOME}/door.scenery", "variant": ""}
    objects["objects"][f"{HOME}/door.scenery"] = {"object": f"{HOME}/door", "type": "scenery", "radius": 0.0, "model": f"{HOME}/door", "whole": {"default": "default"}, "variants": [], "default": ""}
    coil = models.read((out / "models" / f"{COIL}.hkm").read_bytes())
    v = _resized(out, REACTOR, coil, TALL, np.eye(3), np.zeros(3))
    low, high = v.min(0), v.max(0)
    wide = float(max(high[0] - low[0], high[2] - low[2])) / 2 * 0.96
    _solid_file(out, REACTOR, coil[0]["nodes"][0]["name"], np.array([(wide * np.cos(a), y, wide * np.sin(a)) for a in np.radians(np.arange(0, 360, 45)) for y in (low[1], high[1])]))
    objects["ids"][f"film:{REACTOR}"] = {"object": f"{REACTOR}.scenery", "variant": ""}
    objects["objects"][f"{REACTOR}.scenery"] = {"object": REACTOR, "type": "scenery", "radius": 0.0, "model": REACTOR, "whole": {"default": "default"}, "variants": [], "default": ""}
