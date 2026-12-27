"""What hangs loose on things: the cloth of a flag and the antennas of vehicles; and the wall of light around a hill.

``widgets.json`` holds, by their kit paths, ``cloths`` (a grid of points, what it is made of, where it is fastened),
``antennas`` (how long each piece is and its colour) and ``hill``, the surface a hill's wall is drawn with. Lengths are
blocks.
"""
from __future__ import annotations

from typing import Any, Callable

from converter.h3ek import space
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.tagfile import TagFile

#: Tag group -> what the game calls it; the marker field differs.
WIDGETS = {"clwd": ("cloth", "cloth", "marker attachment name"), "ant!": ("antenna", "antenna", "attachment marker name")}
HILL = ("rmhg", "objects/multi/shaders/koth_shield")


def worn(read: Callable[[str], bytes], obj) -> list[list[str]]:
    """An object's widgets the way its other attachments are written."""
    out = []
    for w in obj["widgets"]:
        ref = w["type"]
        if ref and ref.group in WIDGETS:
            kind, extension, marker = WIDGETS[ref.group]
            out.append([kind, ref.path, TagFile(read(f"tags/{ref.path}.{extension}")).root[marker], "", ""])
    return out


def _cloth(root, material) -> dict[str, Any]:
    how = root["properties"]
    shader = root["Shader"]
    return {"marker": root["marker attachment name"], "second": root["secondary axis attachment name"],
            "size": [int(root["grid x dimension"]), int(root["grid y dimension"])],
            "step": [round(root[f"grid spacing {a}"] * space.WU_TO_BLOCKS, 5) for a in "xy"],
            "iterations": int(how["Number iterations"]), "weight": round(how["weight"], 4), "drag": round(how["drag"], 4),
            "wind": round(how["wind_scale"], 4), "flap": round(how["wind_flappiness_scale"], 4),
            "material": material(shader.group, shader.path)}


def _antenna(root) -> dict[str, Any]:
    pieces = list(root["vertices"])
    return {"marker": root["attachment marker name"], "spring": round(root["spring strength coefficient"], 4),
            "bend": [round(root[k], 4) for k in ("point of bend", "starting bend", "ending bend")],
            "pieces": [round(p["length"] * space.WU_TO_BLOCKS, 5) for p in pieces],
            "colour": [round(c, 4) for c in pieces[0]["color"][1:]] if pieces else [0.2, 0.2, 0.2]}


def build(kit: H3EKArchive, objects: dict[str, Any], material) -> tuple[dict[str, Any], set[str]]:
    """@return what goes into ``widgets.json`` and the pictures it shows"""
    out: dict[str, Any] = {"cloths": {}, "antennas": {}, "hill": material(*HILL)}
    for o in objects.values():
        for kind, path, *_ in o.get("attachments", ()):
            if kind == "cloth" and path not in out["cloths"]:
                out["cloths"][path] = _cloth(TagFile(kit.read(f"tags/{path}.cloth")).root, material)
            elif kind == "antenna" and path not in out["antennas"]:
                out["antennas"][path] = _antenna(TagFile(kit.read(f"tags/{path}.antenna")).root)
    seen = [out["hill"], *(c["material"] for c in out["cloths"].values())]
    return out, {m["tex"] for s in seen if s for m in s["maps"].values()}
