"""The grappling hook: a cable and what holds it at its end, made of Halo 3's own parts.

Halo 3 has none, but its maps are full of anchored cables. The bolt and the shackle are those of its cable decorators, the
strands those of the cables over Voi. Every two blocks of the cable hang on a bone of their own, so that the game can lay
it from a wrist to wherever it holds.
"""
from __future__ import annotations

import copy
import json
import struct
from typing import Any

import numpy as np

from converter.h3ek import models

PATH = "ours/tether"
ANCHOR = "levels/dlc/shared/decorators/hook_short/hook_short"
STRANDS, PLAIN = "levels/solo/040_voi/shaders/metals/metal_cable", "levels/dlc/shared/decorators/bitmaps/hook"
#: Bones along the cable, blocks between them, rings between two of them, sides, radius, and blocks one length of strands covers.
BONES, STEP, RINGS, SIDES, RADIUS, LAY = 20, 2.0, 2, 8, 0.02, 0.16
#: How much of the decorator is anchor and not cable, in blocks from the bolt.
HEAD = 0.52


def _material(kit, shaders) -> tuple[dict[str, Any], dict[str, Any]]:
    cable = copy.deepcopy(shaders.shader("rmsh", STRANDS))
    cable["vals"]["albedo_color"] = [2.0, 2.35, 2.9]
    head = copy.deepcopy(cable)
    head["vals"]["albedo_color"] = [0.5, 0.52, 0.56]
    head["shader"] = PLAIN
    head["maps"]["base_map"] = {"tex": PLAIN, "xf": [1.0, 1.0, 0.0, 0.0], "clamp": 0}
    head["maps"].pop("bump_map", None)
    head["opt"]["bump_mapping"] = "off"
    return cable, head


def _cable() -> tuple[np.ndarray, np.ndarray]:
    """It runs along +z from bone to bone; each bone is where its stretch begins."""
    rings = (BONES - 1) * RINGS + 1
    out = np.zeros(rings * (SIDES + 1), models.VERTEX)
    for r in range(rings):
        bone, part = divmod(r, RINGS)
        for s in range(SIDES + 1):
            a = 2.0 * np.pi * s / SIDES
            n = np.array((np.cos(a), np.sin(a), 0.0))
            v = out[r * (SIDES + 1) + s]
            # In the space of the bones as they lie at rest, one behind the other.
            v["position"] = n * RADIUS + (0.0, 0.0, r * STEP / RINGS)
            v["uv"] = (s / SIDES, r * STEP / RINGS / LAY)
            v["normal"][:3] = np.round(n * 32767)
            v["tangent"][:3] = np.round(np.array((-np.sin(a), np.cos(a), 0.0)) * 32767)
            v["tangent"][3] = 32767
            share = part / RINGS
            v["bones"] = (bone + 1, min(bone + 2, BONES), 0, 0)
            v["weights"] = (255 - round(share * 255), round(share * 255), 0, 0)
            v["light"][:3] = np.round(n * 127)
            v["light"][3] = 127
    index = []
    for r in range(rings - 1):
        for s in range(SIDES):
            a, b = r * (SIDES + 1) + s, (r + 1) * (SIDES + 1) + s
            index += [a, b, a + 1, b, b + 1, a + 1]
    return out, np.array(index, "<u2")


def build(kit, shaders) -> bytes:
    """The model: bone 0 holds the anchor, whose cable leaves along +z, the others the cable."""
    _, v, i = models.read(models.convert(kit.read(f"tags/{ANCHOR}.render_model"), lambda g, p: None))
    tri = i.reshape(-1, 3)
    keep = tri[(v["position"][tri][:, :, 0] < HEAD).all(1)]
    used, back = np.unique(keep, return_inverse=True)
    head = v[used].copy()
    # The decorator's cable leaves along +x; here everything runs along +z, and the cable in the middle of it.
    end = head["position"][head["position"][:, 0] > HEAD - 0.12]
    head["position"] -= (0.0, (end[:, 1].min() + end[:, 1].max()) / 2.0, (end[:, 2].min() + end[:, 2].max()) / 2.0)
    turn = np.array(((0.0, 0.0, -1.0), (0.0, 1.0, 0.0), (1.0, 0.0, 0.0)))
    head["position"] = head["position"] @ turn.T
    for part in ("normal", "tangent"):
        head[part][:, :3] = np.round(head[part][:, :3] @ turn.T)
    head["bones"], head["weights"] = 0, (255, 0, 0, 0)
    head["light"][:, :3] = head["normal"][:, :3] // 258
    head["light"][:, 3] = 127
    anchor = back.reshape(-1).astype("<u2")
    cable, strands = _cable()
    box = lambda m: [round(float(x), 4) for x in (*m["position"].min(0), *m["position"].max(0))]  # noqa: E731
    header = {
        "name": "tether",
        "nodes": [{"name": "anchor", "parent": -1, "t": [0.0, 0.0, 0.0], "r": [0.0, 0.0, 0.0, 1.0]}]
        + [{"name": f"cable_{b}", "parent": 0, "t": [0.0, 0.0, b * STEP], "r": [0.0, 0.0, 0.0, 1.0]} for b in range(BONES)],
        "markers": [], "materials": list(_material(kit, shaders)),
        "meshes": [{"vertex": 0, "vertices": len(cable), "parts": [{"material": 0, "start": 0, "count": len(strands)}], "box": box(cable)},
                   {"vertex": len(cable), "vertices": len(head), "parts": [{"material": 1, "start": len(strands), "count": len(anchor)}], "box": box(head)}],
        "regions": [{"name": "cable", "perms": [{"name": "default", "mesh": 0}]}, {"name": "anchor", "perms": [{"name": "default", "mesh": 1}]}],
    }
    text = json.dumps(header, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    return models.MAGIC + struct.pack("<3I", len(text), len(cable) + len(head), len(strands) + len(anchor)) + text + cable.tobytes() + head.tobytes() + strands.tobytes() + anchor.tobytes()


def entry() -> tuple[dict[str, str], dict[str, Any]]:
    """How the game finds it: its row under ``ids`` and the object it names."""
    return {"object": f"{PATH}.scenery", "variant": ""}, {"object": PATH, "type": "scenery", "radius": 0.0, "model": PATH, "variants": [], "default": ""}
