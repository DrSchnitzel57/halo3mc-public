"""What hangs over a Halo level: the pictures its skies are painted with, and the air its artists set.

``sky.json``::

    {"pictures": {what: kit path of the bitmap}, "airs": {level: [{setting: value}]}}

The game builds its own sky from these (a level's sky dome is painted for one hour and one direction, and
Minecraft's sun moves), so only pictures that repeat or stand by themselves are taken.
"""
from __future__ import annotations

from converter.h3ek.tagfile import TagFile

_RING = "levels/solo/120_halo/sky/bitmaps/"
PICTURES = {
    # The ring's own ground, its built-up edges, and the lights in them.
    "land": _RING + "ring_loop_terrain_base", "peaks": _RING + "waypoint_terrain", "wall": _RING + "ring_loop_interior",
    "lights": _RING + "ring_loop_interior_illum",
    # Narrows' broken cloud, The Ark's puffs and the Citadel's high wisps, Valhalla's bank along the horizon.
    "cloud": "levels/multi/chill/sky/bitmaps/clouds_altocumulus",
    "puffs": "levels/solo/070_waste/sky/bitmaps/070la_clouds_detail_1",
    "wisps": "levels/solo/100_citadel/sky/bitmaps/clouds_high_detail_1",
    "bank": "levels/multi/riverworld/sky/bitmaps/clouds_horizon",
    "stars": "levels/solo/130_epilogue/sky/bitmaps/stars_epilogue",
    "nebula": "levels/solo/130_epilogue/sky/bitmaps/nebula_clouds",
    "giant": "levels/multi/s3d_waterfall/sky/bitmaps/planet_wf_02",
    "sun": "levels/multi/riverworld/sky/bitmaps/sundisk",
}
AIRS = {
    "halo": "levels/solo/120_halo/sky/halo", "valhalla": "levels/multi/riverworld/sky/riverworld",
    "guardian": "levels/multi/guardian/sky/guardian", "jungle": "levels/solo/010_jungle/sky/jungle_atmosphere",
}


def _plain(value):
    if isinstance(value, float):
        return round(value, 6)
    if isinstance(value, (tuple, list)):
        return [_plain(v) for v in value]
    return value if isinstance(value, (int, str, bool)) else str(value)


def export_sky(kit) -> dict:
    airs = {}
    for name, path in AIRS.items():
        rows = []
        root = TagFile(kit.read(f"tags/{path}.sky_atm_parameters")).root
        for row in root["atmosphere settings"]:
            rows.append({k.lower().split("[")[0].strip().replace(" ", "_").replace("-", "_"): _plain(row[k]) for k in row.keys()
                         if not hasattr(row[k], "path")})
        airs[name] = rows
    return {"pictures": dict(PICTURES), "airs": airs}
