"""Halo materials: which shading each surface uses and every number, colour and map it feeds it.

A kit shader names one option per category (albedo, bump mapping, material model, ...) plus the
parameters it changes; every other parameter takes the default its option tag declares. The result
here is one plain dictionary per shader with nothing left to look up:

``opt``   category -> chosen option name
``maps``  parameter -> {"tex": kit bitmap, "xf": [scale x, scale y, move x, move y], "clamp": n}
``vals``  parameter -> number or [r, g, b]
``anim``  everything that moves: parameter, what it drives, its input and its function
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Callable

from converter.h3ek import functions
from converter.h3ek.tagfile import TagError, TagFile

EXTENSIONS = {
    "rmsh": "shader", "rmhg": "shader_halogram", "rmct": "shader_cortana", "rmtr": "shader_terrain",
    "rmfl": "shader_foliage", "rmcs": "shader_custom", "rmsk": "shader_skin", "rmd ": "shader_decal",
    "rmw ": "shader_water", "rmzo": "shader_zonly", "rmss": "shader_screen", "rmgl": "shader_glass",
}
BITMAP, COLOUR, REAL, INTEGER, BOOLEAN, ARGB = range(6)
#: Animated parameter targets: value, colour, uniform scale, scale x/y, move x/y, frame, alpha.
TARGETS = ("value", "color", "scale", "sx", "sy", "tx", "ty", "frame", "alpha")
#: Parameters the engine fills in at run time; their stored value means nothing.
SKIP = {"g_sampler_cc0236", "g_sampler_dd0236", "g_sampler_c78d78", "dynamic_environment_map_0",
        "dynamic_environment_map_1", "depth_buffer", "scene_ldr_texture"}


def _argb(value: int) -> list[float]:
    return [round(((value >> s) & 255) / 255.0, 5) for s in (16, 8, 0)]


@dataclass
class ShaderLibrary:
    """Reads kit shaders. ``read`` returns a tag's bytes by kit path (``tags/...``)."""

    read: Callable[[str], bytes]
    _definitions: dict[str, list[tuple[str, list[tuple[str, str]]]]] = field(default_factory=dict)
    _options: dict[str, list[dict[str, Any]]] = field(default_factory=dict)
    _shaders: dict[tuple[str, str], dict[str, Any]] = field(default_factory=dict)

    def categories(self, path: str) -> list[tuple[str, list[tuple[str, str]]]]:
        if path not in self._definitions:
            root = TagFile(self.read(f"tags/{path}.render_method_definition")).root
            self._definitions[path] = [
                (c["category name"], [(o["option name"], o["option"].path if o["option"] else "")
                                      for o in c["options"]]) for c in root["categories"]]
        return self._definitions[path]

    def defaults(self, option: str) -> list[dict[str, Any]]:
        if option not in self._options:
            rows = []
            try:
                declared = TagFile(self.read(f"tags/{option}.render_method_option")).root["parameters"]
            except TagError:
                declared = ()
            for p in declared:
                rows.append({
                    "name": p["parameter name"], "type": p["parameter type"],
                    "bitmap": p["default bitmap"].path if p["default bitmap"] else "",
                    "real": p["default real value"], "int": p["default int/bool value"],
                    "color": p["default color"] & 0xFFFFFFFF, "scale": p["default bitmap scale"] or 1.0,
                    "clamp": p["default address mode"], "extern": p["source extern"]})
            self._options[option] = rows
        return self._options[option]

    def shader(self, group: str, path: str) -> dict[str, Any]:
        key = (group, path)
        if key not in self._shaders:
            self._shaders[key] = self._read_shader(group, path)
        return self._shaders[key]

    def _read_shader(self, group: str, path: str) -> dict[str, Any]:
        extension = EXTENSIONS.get(group)
        if extension is None:
            raise KeyError(f"no shader group {group!r} ({path})")
        root = TagFile(self.read(f"tags/{path}.{extension}")).root
        out = {"shader": path, "group": group.strip(), **self.method(root["render_method"])}
        name = root.get("material name")
        if name:
            out["surface"] = name
        return out

    def method(self, method: Any) -> dict[str, Any]:
        """The same for a shading method inside another tag (particles, trails, decals)."""
        out: dict[str, Any] = {"opt": {}, "maps": {}, "vals": {}, "anim": []}
        declared: set[str] = set()
        chosen = [o["short"] for o in method["options"]]
        for i, (category, options) in enumerate(self.categories(method["definition"].path)):
            index = chosen[i] if i < len(chosen) else 0
            name, option = options[index] if 0 <= index < len(options) else options[0]
            out["opt"][category] = name
            for p in self.defaults(option) if option else ():
                if p["name"] in SKIP:
                    continue
                declared.add(p["name"])
                self._default(out, p)
        for p in method["parameters"]:
            # Artists switch options and the old numbers stay in the tag; the engine ignores them.
            if p["parameter name"] in declared:
                self._apply(out, p)
        out["maps"] = {k: v for k, v in out["maps"].items() if v["tex"]}
        if method.get("sort layer"):
            out["layer"] = method["sort layer"]
        return out

    @staticmethod
    def _default(out: dict[str, Any], p: dict[str, Any]) -> None:
        name, kind = p["name"], p["type"]
        if kind == BITMAP:
            if p["bitmap"]:
                out["maps"].setdefault(name, {"tex": p["bitmap"], "xf": [p["scale"], p["scale"], 0.0, 0.0],
                                              "clamp": p["clamp"]})
        elif p["extern"]:
            out["vals"].setdefault(name, 1.0)
        elif kind in (COLOUR, ARGB):
            out["vals"].setdefault(name, _argb(p["color"]))
            if kind == ARGB:
                out["vals"].setdefault(name + ".a", p["real"] or 1.0)
        elif kind == REAL:
            out["vals"].setdefault(name, p["real"])
        else:
            out["vals"].setdefault(name, p["int"])

    @staticmethod
    def _apply(out: dict[str, Any], p: Any) -> None:
        name, kind = p["parameter name"], p["parameter type"]
        if name in SKIP:
            return
        slot = None
        if kind == BITMAP:
            slot = out["maps"].setdefault(name, {"tex": "", "xf": [1.0, 1.0, 0.0, 0.0], "clamp": 0})
            if p["bitmap"]:
                # The size an option gives goes with its own picture; an artist's fits as painted until he says otherwise.
                slot["tex"], slot["xf"] = p["bitmap"].path, [1.0, 1.0, 0.0, 0.0]
            # What a map does past its edges only counts where its flags say so; what is left over in the fields does not.
            flags = p["bitmap flags"]
            if flags & 2:
                slot["clamp"] = p["bitmap address mode"]
            if flags & 12:
                both = slot["clamp"] if isinstance(slot["clamp"], list) else [slot["clamp"]] * 2
                slot["clamp"] = [p.get("bitmap address mode x") or 0 if flags & 4 else both[0], p.get("bitmap address mode y") or 0 if flags & 8 else both[1]]
        elif kind == REAL and p["real"]:
            out["vals"][name] = p["real"]
        elif kind in (INTEGER, BOOLEAN):
            out["vals"][name] = p["int/bool"]
        for a in p["animated parameters"]:
            target = TARGETS[a["type"]]
            function = functions.decode(bytes(a["function"]["data"]))
            still = functions.constant(function, bool(a["range name"]))
            if still is None:
                out["anim"].append({"p": name, "on": target, "in": a["input name"], "range": a["range name"],
                                    "period": round(a["time period"], 5), "fn": function})
                # The value it has with every input at rest, for anything that does not animate it.
                still = functions.evaluate(function, 0.0)
            if slot is not None:
                xf = slot["xf"]
                if target == "scale":
                    xf[0] = xf[1] = still
                elif target in ("sx", "sy", "tx", "ty"):
                    xf[("sx", "sy", "tx", "ty").index(target)] = still
                elif target == "frame":
                    slot["frame"] = still
            elif target == "value":
                out["vals"][name] = still
            elif target == "color":
                out["vals"][name] = still[:3] if isinstance(still, list) else [still] * 3
            elif target == "alpha":
                out["vals"][name + ".a"] = still
