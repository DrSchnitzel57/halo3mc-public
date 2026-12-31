"""Kit animation graphs to the game's animation file: every motion, and the graph that picks them.

One file holds a whole ``.model_animation_graph``: the skeleton, all animations at Bungie's own
quality (the kit keeps the uncompressed originals next to the shipped ones), and the tables Halo
uses to choose between them: stance, weapon class, weapon, then action; the same for overlays, for
flinches and deaths by direction, and for the transitions between states.

``HKA1``, little endian::

    char[4] magic   u32 json bytes   u32 data bytes   u32 zero
    json (padded to 4 bytes)
    data

Every animation's data starts at its ``at``::

    u8 still turns, still moves, still scales, live turns, live moves, live scales, travel floats, zero
    u8 step[live turns + live moves]      frames between keys; the last frame is always a key
    u8 node[...]                          still turns, moves, scales, then live turns, moves, scales
    (padded to 4)
    s16 turn[4] / f32 move[3] / f32 scale  per still node
    s16 turn[4][keys]                      per live turn
    f32 move[3][keys]                      per live move
    f32 scale[frames]                      per live scale
    f32 travel[frames][travel floats]      how far the whole body goes each frame: x, z, then y, turn

Positions and turns are relative to the parent node, in Minecraft model space (see ``space``).
"""
from __future__ import annotations

import json
import math
import struct
from typing import Any

import numpy as np

from converter.h3ek import space
from converter.h3ek.tagfile import Struct, TagFile

MAGIC = b"HKA1"
#: Largest error a dropped key may cause: half-angle cosine (0.12 degrees) and blocks.
TURN_SLACK, MOVE_SLACK = 1.0 - math.cos(math.radians(0.06)), 0.0015
STEPS = (8, 6, 4, 3, 2)
#: Halo's frame events that something listens to.
EVENTS = {0: "key", 1: "second key", 2: "left foot", 3: "right foot", 4: "may interrupt", 9: "shuffle",
          10: "body impact"}


def turns(q: np.ndarray) -> np.ndarray:
    """Halo quaternions (..., xyzw) to model space, unit length."""
    q = np.asarray(q, np.float64)
    q = np.stack([-q[..., 1], q[..., 2], -q[..., 0], q[..., 3]], -1)
    n = np.linalg.norm(q, axis=-1, keepdims=True)
    n[n < 1e-9] = 1.0
    return q / n


def _nodes(flags: bytes, count: int) -> list[list[int]]:
    """Which nodes turn, move and scale: three bit sets."""
    if not flags:
        return [[], [], []]
    words = np.frombuffer(flags, "<u4").reshape(3, -1)
    return [[n for n in range(count) if words[c, n >> 5] >> (n & 31) & 1] for c in range(3)]


def _block(data: bytes, frames: int, nodes: list[list[int]]):
    """One codec block: turns [node, frame, 4], moves [node, frame, 3], scales [node, frame]."""
    turn = np.zeros((0, frames, 4))
    move = np.zeros((0, frames, 3))
    scale = np.zeros((0, frames))
    if len(data) < 20 or not any(nodes):
        return turn, move, scale
    codec, rc, pc, sc = data[0], data[1], data[2], data[3]
    if (rc, pc, sc) != tuple(len(n) for n in nodes):
        raise ValueError(f"codec {codec} has {rc}/{pc}/{sc} tracks for {[len(n) for n in nodes]} nodes")
    at_move, at_scale = struct.unpack_from("<II", data, 12)
    if codec not in (1, 2, 3, 8):
        raise ValueError(f"codec {codec} is not an original")
    if codec == 1:
        per_turn, per_move, per_scale, wide, frames_in = 8, 12, 4, False, 1
    else:
        per_turn, per_move, per_scale = struct.unpack_from("<III", data, 20)
        wide, frames_in = codec in (2, 8), frames
    size = 16 if wide else 8

    def rows(base: int, count: int, stride: int, item: int, dtype: str, parts: int) -> np.ndarray:
        stride = max(stride, item * frames_in)
        out = np.zeros((count, frames_in, parts))
        for i in range(count):
            out[i] = np.frombuffer(data, dtype, frames_in * parts, base + i * stride).reshape(frames_in, parts)
        return out

    if rc:
        raw = rows(32, rc, per_turn, size, "<f4" if wide else "<i2", 4)
        turn = turns(raw if wide else raw / 32767.0)
    if pc:
        move = space.points(rows(at_move, pc, per_move, 12, "<f4", 3).reshape(-1, 3)).reshape(pc, frames_in, 3)
    if sc:
        scale = rows(at_scale, sc, per_scale, 4, "<f4", 1)[..., 0]
    return turn, move, scale


def _step(values: np.ndarray, turning: bool) -> int:
    """The widest key spacing that keeps every dropped frame within the slack."""
    frames = len(values)
    for step in STEPS:
        if frames <= step + 1:
            continue
        keys = np.unique(np.r_[np.arange(0, frames, step), frames - 1])
        at = np.searchsorted(keys, np.arange(frames), "right") - 1
        at = np.minimum(at, len(keys) - 2)
        t = ((np.arange(frames) - keys[at]) / (keys[at + 1] - keys[at]))[:, None]
        a, b = values[keys[at]], values[keys[at + 1]]
        guess = a + (b - a) * t
        if turning:
            guess /= np.maximum(np.linalg.norm(guess, axis=1, keepdims=True), 1e-9)
            if (1.0 - np.abs((guess * values).sum(1))).max() < TURN_SLACK:
                return step
        elif np.abs(guess - values).max() < MOVE_SLACK:
            return step
    return 1


def _keys(frames: int, step: int) -> np.ndarray:
    return np.arange(frames) if step == 1 else np.unique(np.r_[np.arange(0, frames, step), frames - 1])


def pack(blob: bytes, sizes: Struct, frames: int, count: int, kind: int, exact: bool, whole: bool = True) -> bytes:
    """One animation. ``exact`` keeps every frame (aiming grids are not played, they are looked up).

    ``whole`` animations pose every node. The others (overlays, replacements) only touch the nodes they
    animate: what they store for the rest is the pose they were made over, which must not be played.
    """
    at, part = 0, {}
    for name in ("default_data", "compressed_data", "static_node_flags", "animated_node_flags", "movement_data",
                 "pill_offset_data", "uncompressed_data"):
        part[name] = blob[at:at + sizes[name]]
        at += sizes[name]
    if at != len(blob):
        raise ValueError(f"animation data is {len(blob)} bytes, its parts {at}")
    still, live = _nodes(part["static_node_flags"], count), _nodes(part["animated_node_flags"], count)
    s_turn, s_move, s_scale = _block(part["default_data"], frames, still)
    l_turn, l_move, l_scale = _block(part["uncompressed_data"], frames, live)

    # A "live" track that never changes is a still one.
    def split(values: np.ndarray, nodes: list[int], calm) -> tuple[list[int], list[np.ndarray], list[int], list]:
        a, b, c, d = [], [], [], []
        for node, track in zip(nodes, values):
            if calm(track):
                a.append(node)
                b.append(track[0])
            else:
                c.append(node)
                d.append(track)
        return a, b, c, d

    calm_turn = lambda t: (1.0 - np.abs((t * t[0]).sum(1))).max() < 1e-7  # noqa: E731
    calm = lambda t: np.abs(t - t[0]).max() < 1e-5  # noqa: E731
    if not whole:
        still, s_turn, s_move, s_scale = [[], [], []], [], [], []
    more, extra, turn_nodes, turn_tracks = split(l_turn, live[0], calm_turn)
    st = [still[0] + more, [t[0] for t in s_turn] + extra]
    more, extra, move_nodes, move_tracks = split(l_move, live[1], calm)
    sm = [still[1] + more, [t[0] for t in s_move] + extra]
    more, extra, scale_nodes, scale_tracks = split(l_scale, live[2], calm)
    ss = [still[2] + more, [t[0] for t in s_scale] + extra]
    # An animated node overrides its own still value.
    st = _without(st, turn_nodes)
    sm = _without(sm, move_nodes)
    ss = _without(ss, scale_nodes)

    for track in turn_tracks:  # neighbouring keys on the same side, so blending goes the short way
        flips = np.sign((track[1:] * track[:-1]).sum(1))
        flips[flips == 0] = 1
        track[1:] *= np.cumprod(flips)[:, None]
    steps = [1 if exact else _step(t, True) for t in turn_tracks] + [1 if exact else _step(t, False) for t in move_tracks]
    floats = {0: 0, 1: 2, 2: 3, 3: 4}.get(kind, 0)
    travel = b""
    if floats and len(part["movement_data"]) >= frames * floats * 4:
        raw = np.frombuffer(part["movement_data"], "<f4", frames * floats).reshape(frames, floats).astype(np.float64)
        blocks = space.WU_TO_BLOCKS
        columns = [-raw[:, 1] * blocks, -raw[:, 0] * blocks]
        columns += [raw[:, 2] * blocks, raw[:, 3]] if floats == 4 else [np.zeros(frames), raw[:, 2]] if floats == 3 else []
        travel = np.stack(columns, 1).astype("<f4").tobytes()
        floats = len(columns)
    else:
        floats = 0
    head = struct.pack("<8B", len(st[0]), len(sm[0]), len(ss[0]), len(turn_nodes), len(move_nodes), len(scale_nodes),
                       floats, 0) + bytes(steps)
    head += bytes([*st[0], *sm[0], *ss[0], *turn_nodes, *move_nodes, *scale_nodes])
    head += b"\0" * (-len(head) % 4)
    snorm = lambda q: np.clip(np.rint(np.asarray(q) * 32767), -32767, 32767).astype("<i2").tobytes()  # noqa: E731
    f32 = lambda v: np.asarray(v, "<f4").tobytes()  # noqa: E731
    body = [snorm(st[1]), f32(sm[1]), f32(ss[1])]
    body += [snorm(t[_keys(frames, s)]) for t, s in zip(turn_tracks, steps)]
    body += [f32(t[_keys(frames, s)]) for t, s in zip(move_tracks, steps[len(turn_tracks):])]
    body += [f32(t) for t in scale_tracks]
    return head + b"".join(body) + travel


def _without(still: list, live: list[int]) -> list:
    keep = [i for i, node in enumerate(still[0]) if node not in live]
    return [[still[0][i] for i in keep], [still[1][i] for i in keep]]


# ---------------------------------------------------------------------- the graph


def _own(ref: Struct) -> int:
    """An animation reference: its number, plus 65536 per step into the list of ``parents``; -1 for none."""
    number, graph = ref["animation"], ref["graph index"]
    return -1 if number < 0 else number + 65536 * (graph + 1)


def _table(rows, what: str = "animation") -> dict[str, int]:
    out = {}
    for row in rows:
        index = _own(row[what])
        if index >= 0 and row["label"]:
            out.setdefault(row["label"], index)
    return out


def _modes(content: Struct) -> dict[str, Any]:
    modes: dict[str, Any] = {}
    for mode in content["modes"]:
        for held in mode["weapon class"]:
            for kind in held["weapon type"]:
                entry: dict[str, Any] = {}
                if actions := _table(kind["actions"]):
                    entry["a"] = actions
                if overlays := _table(kind["overlays"]):
                    entry["o"] = overlays
                hurt = {}
                for row in kind["death and damage"]:
                    ways = [[_own(r["animation"]) for r in way["regions"]] for way in row["directions"]]
                    if any(i >= 0 for way in ways for i in way):
                        hurt[row["label"]] = ways
                if hurt:
                    entry["d"] = hurt
                moves = {}
                for row in kind["transitions"]:
                    ends = {d["full name"]: _own(d["animation"]) for d in row["destinations"]}
                    ends = {k: v for k, v in ends.items() if v >= 0 and k}
                    if ends:
                        moves[row["full name"]] = ends
                if moves:
                    entry["t"] = moves
                if entry:
                    modes.setdefault(mode["label"], {}).setdefault(held["label"], {})[kind["label"]] = entry
    return modes


def grips(content: Struct) -> list[list[str]]:
    """Where hands and feet go: ``[mode, weapon class, marker on the body, marker on what it holds]``.

    A row without a weapon class belongs to a seat (or a stance) as a whole: the driver's hands on the
    wheel, the gunner's feet on the plate.
    """
    out = []
    for mode in content["modes"]:
        for point in mode["mode ik"]:
            if point["marker"]:
                out.append([mode["label"], "", point["marker"], point["attach to marker"]])
        for held in mode["weapon class"]:
            for point in held["weapon ik"]:
                if point["marker"]:
                    out.append([mode["label"], held["label"], point["marker"], point["attach to marker"]])
    return out


def _suspension(content: Struct) -> list[dict[str, Any]]:
    """Wheels and tread arms: the overlay to play as a marker's height above the ground goes from
    fully hanging to fully pressed (blocks), whole and with the wheel shot off."""
    rows = []
    for r in content["vehicle suspension"]:
        if (index := _own(r["animation"])) < 0:
            continue
        row = {"label": r["label"], "anim": index, "marker": r["marker name"]}
        for key, name in (("hang", "full extension ground_depth"), ("press", "full compression ground_depth"),
                          ("bare_hang", "destroyed full extension ground_depth"),
                          ("bare_press", "destroyed full compression ground_depth")):
            if r.get(name):
                row[key] = round(r[name] * space.WU_TO_BLOCKS, 4)
        if r.get("region name"):
            row["region"] = r["region name"]
        rows.append(row)
    return rows


def _path(ref) -> str:
    return ref.path if ref else ""


def convert(tag: bytes) -> tuple[bytes, list[str]]:
    """The whole file, and what could not be read."""
    root = TagFile(tag).root
    d = root["definitions" if "definitions" in root else "resources"]
    content = root["content"]
    data, rows, problems = bytearray(), [], []
    members: dict[int, Any] = {}

    def packed(a: Struct) -> bytes:
        aims, whole = a["blend screen"] >= 0, a["type" if "type" in a else "animation type"] == 0
        if "animation data" in a:  # older graphs keep each animation's data in place
            return pack(bytes(a["animation data"]), a["data sizes"], a["frame count"], a["node count"] & 0xff,
                        a["frame info type"], aims, whole)
        group = a["resource_group"]
        if group not in members:
            members[group] = root["tag resource groups"][group]["tag_resource"]["group_members"]
        m = members[group][a["resource_group_member"]]
        return pack(bytes(m["animation_data"]), m["data sizes"], m["frame count"], m["node count"] & 0xff,
                    m["movement_data_type"], aims, whole)

    for a in d["animations"]:
        row: dict[str, Any] = {"n": a["name"], "f": a["frame count"], "t": a["type" if "type" in a else "animation type"]}
        try:
            row_data = packed(a)
            row["at"] = len(data)
            data += row_data
            data += b"\0" * (-len(data) % 4)
        except Exception as error:  # noqa: BLE001 - one broken animation must not cost the graph
            problems.append(f"{a['name']}: {type(error).__name__} {error}")
        for key, field, none in (("l", "loop frame index", 0), ("s", "blend screen", -1), ("nx", "next animation", -1)):
            if a[field] != none:
                row[key] = a[field]
        if a["weight"]:
            row["w"] = round(a["weight"], 5)
        if events := [[e["frame"], e["type"]] for e in a["frame events"] if e["type"] in EVENTS]:
            row["ev"] = events
        if sounds := [[e["frame"], e["sound"], e["marker name"]] for e in a["sound events"] if e["sound"] >= 0]:
            row["sn"] = sounds
        if effects := [[e["frame"], e["effect"], e["marker name"]] for e in a["effect events"] if e["effect"] >= 0]:
            row["fx"] = effects
        parents = []
        for p in a["object-space parent nodes"]:
            if p["component flags"] & 1:
                o = p["orientation"]
                q = turns(np.array([o["rotation x"], o["rotation y"], o["rotation z"], o["rotation w"]]))
                parents.append([p["node_index"], *(round(float(v), 6) for v in q)])
        if parents:
            row["os"] = parents
        rows.append(row)
    screens = []
    for s in d["blend screens"]:
        a = s["aiming screen"]
        screens.append([round(a["left yaw per frame"], 5), round(a["right yaw per frame"], 5), a["left frame count"],
                        a["right frame count"], round(a["down pitch per frame"], 5), round(a["up pitch per frame"], 5),
                        a["down pitch frame count"], a["up pitch frame count"]])
    parents = [_path(r["inherited graph"]) for r in root["run time data"]["inheritence list"]]
    if not parents and d["parent animation graph"]:
        parents = [d["parent animation graph"].path]
    table = {"parents": parents, "nodes": [[n["name"], n["parent node index"]] for n in d["skeleton nodes"]], "screens": screens,
             "sounds": [_path(s["sound"]) for s in d["sound references"]],
             "effects": [_path(e["effect"]) for e in d["effect references"]],
             "anims": rows, "modes": _modes(content), "ik": grips(content)}
    if suspension := _suspension(content):
        table["suspension"] = suspension
    # Overlays the object plays from one of its own values: fan spin, rounds left in a needler.
    if driven := [[r["label"], _own(r["animation"]), r["function"]] for r in content["object overlays"]
                  if _own(r["animation"]) >= 0]:
        table["driven"] = driven
    text = json.dumps(table, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    return MAGIC + struct.pack("<III", len(text), len(data), 0) + text + bytes(data), problems


def read(data: bytes) -> tuple[dict[str, Any], bytes]:
    if data[:4] != MAGIC:
        raise ValueError("not a Halo animation file")
    text, size, _ = struct.unpack_from("<III", data, 4)
    return json.loads(data[16:16 + text]), data[16 + text:16 + text + size]
