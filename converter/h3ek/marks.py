"""Bungie's decals in a level: signs, cracks, streaks of water, moss. Each is cut out of the surfaces it lies on.

A decal looks out along its own z and its top is towards x; it is as high as its radius twice over and as wide as its
picture makes it.
"""
from __future__ import annotations

from typing import Any

import numpy as np

from converter.h3ek import effects, masonry, space
from converter.h3ek.tagfile import TagFile

#: How far in front of and behind its middle a decal reaches at least, in blocks: walls of blocks lie a little off.
DEEP = 0.9
#: A surface leaning away more than this is not covered.
LEAN = 0.35
#: What a decal is lifted off, so that it is never fought over.
LIFT = 0.004


class Marks:
    """All decals of a level; is shown every surface once and keeps what of it they cover."""

    def __init__(self, kit, shaders, scenario, shift: np.ndarray) -> None:
        reader = effects.Effects(kit, shaders)
        self.looks: list[dict[str, Any]] = []
        self.pictures: set[str] = set()
        kinds = []
        used = {int(d["decal palette index"]) for d in scenario["decals"]}
        for i, row in enumerate(scenario["decal palette"]):
            ref = row[next(iter(row.keys()))]
            own = []
            if i in used and ref:
                root = TagFile(kit.read(f"tags/{ref.path}.decal_system")).root
                for mark, whole in zip(reader._decal_system(root)["marks"], root["decals"]):
                    material = shaders.method(whole["actual shader?"])
                    base = material["maps"].get("base_map")
                    if not base or not mark.get("size") or f"tags/{base['tex']}.bitmap" not in kit.entries:
                        continue
                    picture = TagFile(kit.read(f"tags/{base['tex']}.bitmap")).root["bitmaps"][0]
                    frame = (mark["frames"] or [[0, 0, 1, 1]])[0]
                    size = mark["size"] if isinstance(mark["size"], list) else [mark["size"]] * 2
                    own.append((len(self.looks), (size[0] + size[1]) / 2 * space.WU_TO_BLOCKS,
                                picture["width"] * frame[2] / max(picture["height"] * frame[3], 1e-6), frame))
                    self.looks.append(self._look(ref.path, material))
                    self.pictures |= {m["tex"] for m in self.looks[-1]["maps"].values()}
            kinds.append(own)
        rows = []
        for d in scenario["decals"]:
            if not 0 <= d["decal palette index"] < len(kinds):
                continue
            turn = space.AXES @ space.quat_matrix(d["rotation"])
            for look, radius, wide, frame in kinds[d["decal palette index"]]:
                high = radius * (d["scale"] or 1.0)
                rows.append((*(space.points(d["position"])[0] + shift), *-turn[:, 1], *turn[:, 0], *turn[:, 2], high * wide, high, look, *frame))
        self.rows = np.array(rows, float).reshape(-1, 19)
        self.found: list[tuple] = []

    @staticmethod
    def _look(path: str, material: dict[str, Any]) -> dict[str, Any]:
        """A decal's shader said in the words of the shaders of walls."""
        blend = material["opt"].get("blend_mode", "alpha_blend")
        base = {**material["maps"]["base_map"], "clamp": 1}
        maps = {"base_map": base}
        opt = {"albedo": "default", "blend_mode": {"opaque": "alpha_blend", "add_src_times_dstalpha": "additive", "maximum": "additive"}.get(blend, blend),
               "material_model": "diffuse_only", "bump_mapping": "off"}
        if "bump_map" in material["maps"]:
            maps["bump_map"], opt["bump_mapping"] = {**material["maps"]["bump_map"], "clamp": 1}, "standard"
        return {"shader": path, "group": "rmsh", "opt": opt, "maps": maps, "vals": {}, "anim": []}

    def take(self, at: np.ndarray, normal: np.ndarray, count: np.ndarray, extra: np.ndarray, kind: int, on: np.ndarray | None = None) -> None:
        """
        Shows some flat pieces of surface.

        :param at: corners, pieces x most corners x 3; :param normal: which way each piece looks
        :param extra: whatever else belongs to every corner; :param kind: what the fourth number of their normals is
        """
        if not len(at) or not len(self.rows):
            return
        there = np.arange(at.shape[1])[None] < count[:, None]
        low = np.where(there[..., None], at, 1e9).min(1)
        high = np.where(there[..., None], at, -1e9).max(1)
        for row in self.rows:
            middle, side, up, out, (wide, tall), frame = row[0:3], row[3:6], row[6:9], row[9:12], row[12:14], row[15:19]
            deep = max(DEEP, min(wide, tall) * 0.5)
            reach = np.abs(side) * wide + np.abs(up) * tall + np.abs(out) * deep
            near = np.nonzero(((low < middle + reach) & (high > middle - reach)).all(1))[0]
            near = near[normal[near] @ out > LEAN]
            if not len(near):
                continue
            off = at[near] - middle
            poly = np.concatenate([np.stack([off @ side / wide, off @ up / tall, off @ out / deep], 2), at[near], extra[near]], 2)
            left = count[near].copy()
            who = near
            for x, y in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                poly, left = masonry._clip(poly, left, np.tile([-x, -y], (len(poly), 1)).astype(float), np.tile([x, y], (len(poly), 1)).astype(float))
                keep = left >= 3
                poly, left, who = poly[keep], left[keep], who[keep]
                if not len(poly):
                    break
            if not len(poly):
                continue
            inside = np.arange(poly.shape[1])[None] < left[:, None]
            far = np.where(inside, poly[..., 2], 0).sum(1) / left
            keep = np.abs(far) < 1
            poly, left, who = poly[keep], left[keep], who[keep]
            if not len(poly):
                continue
            uv = np.stack([frame[0] + (poly[..., 0] * 0.5 + 0.5) * frame[2], frame[1] + (0.5 - poly[..., 1] * 0.5) * frame[3]], 2)
            place = poly[..., 3:6] + normal[who][:, None] * LIFT
            self.found.append((int(row[14]), kind if on is None else on[who], place, uv, normal[who], np.tile(side, (len(who), 1)), left, poly[..., 6:]))
