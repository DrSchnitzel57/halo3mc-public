"""Halo's effects as the game plays them: every spark, puff, trail, beam, glow, scorch mark and flash.

One small JSON file per kit tag, under ``effects/<kit path>.<kind>.json``, with nothing recoloured or
retimed. Places, sizes and speeds stay in the kit's world units (3.048 blocks) and seconds; directions
are already turned to the game's axes (x right, y up, z back). A property is either

* a plain number, or ``[r, g, b]``, when it never changes, or
* ``{"i", "r", "m", "mi", "fn"}``: the input it follows, the input that picks between its two curves,
  what is then done with a third input (1 add, 2 multiply), and the function (``functions.decode``).

Inputs are numbered the same for every kind (``INPUTS``); a word in place of a number is one of the
values its object keeps, such as ``boost``.
"""
from __future__ import annotations

import json
from pathlib import Path
from typing import Any

from converter.h3ek import bitmaps, functions, space
from converter.h3ek.archive import H3EKArchive
from converter.h3ek.materials import ShaderLibrary
from converter.h3ek.tagfile import Block, Struct, TagFile

#: What an effect starts, by tag group.
KINDS = {"effe": "effect", "cntl": "contrail_system", "ltvl": "light_volume_system", "beam": "beam_system",
         "decs": "decal_system", "ligh": "light", "lens": "lens_flare", "sefc": "area_screen_effect",
         "prt3": "particle", "snd!": "sound", "lsnd": "sound_looping", "jpt!": "damage_effect", "proj": "projectile",
         "foot": "material_effects", "drdf": "damage_response_definition"}
#: Kinds written as files of their own; the rest are only named.
WRITTEN = {"effect", "contrail_system", "light_volume_system", "beam_system", "decal_system", "light",
           "lens_flare", "area_screen_effect", "particle", "material_effects"}


#: The glass of a Spartan's flashlight, the one picture in front of a lamp that is thrown on what it shines on.
FLASHLIGHT = "objects/characters/masterchief/bitmaps/flashlight_gel"
#: What the kit calls each input, by our number. Trails, beams and glows have names of their own.
INPUTS = (
    ("particle age", "profile age", "profile position"),
    ("system age", "emitter age", "contrail age", "beam age", "light volume age"),
    ("particle random", "profile random"),
    ("system random", "emitter random", "contrail random", "beam random", "light volume random"),
    ("particle correlation 1", "profile correlation 1"), ("particle correlation 2", "profile correlation 2"),
    ("particle correlation 3", "profile correlation 3"), ("particle correlation 4", "profile correlation 4"),
    ("system correlation 1", "emitter correlation 1", "contrail correlation 1", "beam correlation 1", "light volume correlation 1"),
    ("system correlation 2", "emitter correlation 2", "contrail correlation 2", "beam correlation 2", "light volume correlation 2"),
    ("particle emission time", "emitter time"), ("location lod", "system lod", "contrail lod", "beam lod", "light volume lod"), ("game time",),
    ("effect a scale",), ("effect b scale",), ("particle rotation",), ("location random",),
    ("distance from emitter",), ("explosion animation",), ("explosion rotation",),
    ("invalid state --- please set again", "inactive (zero)"), ("profile uncapped position",), ("beam length",),
    ("contrail speed",), ("light volume lifespan", "contrail lifespan"),
    ("particle simulation a",), ("particle simulation b",), ("particle velocity",))
_INPUT = {name: i for i, names in enumerate(INPUTS) for name in names}


def _input(node: Struct, field: str) -> int | str:
    value = node[field]
    return value if isinstance(value, str) else _INPUT[node.option(field)]


def _n(value: Any) -> Any:
    if isinstance(value, float):
        return float(f"{value:.6g}")
    if isinstance(value, (tuple, list)):
        return [_n(v) for v in value]
    return value


def _turn(v) -> list[float]:
    """A direction or place in the kit's axes, in the game's; still in world units."""
    return _n([-v[1] + 0.0, v[2] + 0.0, -v[0] + 0.0])


def curve(data: Any) -> Any:
    """A bare function; a number when it is flat."""
    f = functions.decode(bytes(data))
    still = functions.constant(f)
    return _n(still) if still is not None and "g" not in f else f


def prop(p: Struct | None) -> Any:
    """One editable property, see the module text."""
    if p is None or not len(bytes(p["Mapping"]["data"])):
        return 0.0
    f = functions.decode(bytes(p["Mapping"]["data"]))
    modifier = p["Output Modifier"]
    still = functions.constant(f)
    if still is not None and "g" not in f and not modifier:
        return _n(still)
    out = {"i": _input(p, "Input Variable"), "fn": f}
    if "g" in f:
        out["r"] = _input(p, "Range Variable")
    if modifier:
        out["m"], out["mi"] = modifier, _input(p, "Output Modifier Input")
    return out


def between(p: Struct | None, turn=_turn) -> dict[str, Any] | None:
    """A property that slides from one vector to another; None when both are nothing."""
    if p is None:
        return None
    a, b = p["Starting interpolant"], p["Ending interpolant"]
    if not any(a) and not any(b):
        return None
    return {"a": turn(a) if turn else _n(a), "b": turn(b) if turn else _n(b), "at": prop(p)}


def heading(p: Struct | None) -> dict[str, Any] | None:
    """The way particles leave, as two directions (yaw, pitch off the place's own forward)."""
    if p is None:
        return None
    a, b = (tuple(p[k]["Euler angles"]) for k in ("Starting interpolant", "Ending interpolant"))
    if not any(a) and not any(b):
        return None
    return {"a": _n(a), "b": _n(b), "at": prop(p)}


def everything(kit: H3EKArchive) -> list[tuple[str, str]]:
    """Every effect of the kit that belongs to weapons, vehicles, creatures and surfaces. The ones made
    for a single level or cutscene only come along when something else plays them."""
    out = []
    for name in kit.entries:
        path, _, kind = name.removeprefix("tags/").rpartition(".")
        if kind in WRITTEN and not path.startswith(("levels/", "fx/cinematics/", "objects/levels/", "objects/cinematics/")):
            out.append((kind, path))
    return sorted(out)


class Effects:
    """Reads effects and everything they lead to. ``bitmaps`` collects the textures to convert."""

    def __init__(self, kit: H3EKArchive, shaders: ShaderLibrary | None = None) -> None:
        self.kit = kit
        self.shaders = shaders or ShaderLibrary(kit.read)
        self.done: dict[tuple[str, str], dict[str, Any]] = {}
        self.bitmaps: set[str] = set()
        self.sounds: set[tuple[str, str]] = set()
        self.damage: set[str] = set()
        self.objects: set[tuple[str, str]] = set()
        self.problems: list[str] = []
        self._sprites: dict[str, tuple] = {}

    # ------------------------------------------------------------------ walking

    def add(self, kind: str, path: str) -> None:
        """Reads one tag and everything it starts."""
        queue = [(kind, path)]
        while queue:
            kind, path = queue.pop()
            if kind == "sound" or kind == "sound_looping":
                self.sounds.add((kind, path))
                continue
            if kind == "damage_effect":
                self.damage.add(path)
                continue
            if kind not in WRITTEN:
                self.objects.add((kind, path))
                continue
            if (kind, path) in self.done:
                continue
            name = f"tags/{path}.{kind}"
            if name not in self.kit.entries:
                self.problems.append(f"{path}.{kind} is not in the kit")
                continue
            self.done[kind, path] = {}
            try:
                root = TagFile(self.kit.read(name)).root
                self.leads: list[tuple[str, str]] = []
                self.done[kind, path] = getattr(self, "_" + kind)(root)
                queue += self.leads
            except Exception as error:  # noqa: BLE001 - reported, the rest still builds
                self.problems.append(f"{path}.{kind}: {type(error).__name__} {error}")
                del self.done[kind, path]

    def acting(self) -> dict[str, list[dict[str, Any]]]:
        """Effects that do more than show: what they hurt or throw out, when after they start and for how long."""
        out: dict[str, list[dict[str, Any]]] = {}

        def low(value: Any) -> float:
            return round(float(value[0] if isinstance(value, list) else value), 4)

        for (kind, path), effect in self.done.items():
            start = 0.0
            for event in effect.get("events", ()) if kind == "effect" else ():
                start += low(event.get("delay", 0.0))
                for part in event.get("parts", ()):
                    what, name = part["is"]
                    if what not in ("damage_effect", "projectile"):
                        continue
                    row = {"hurt" if what == "damage_effect" else "round": name, "from": round(start, 4),
                           "for": low(event.get("time", 0.0)), "at": effect.get("places", [""])[part.get("at", 0)]
                           if part.get("at", 0) < len(effect.get("places", ())) else "",
                           **{k: part[k] for k in ("speed", "cone", "way") if k in part}}
                    if "cone" in effect and what == "projectile":
                        row["rings"] = effect["cone"]
                    out.setdefault(path, []).append({k: v for k, v in row.items() if v not in (0.0, "")})
                start += low(event.get("time", 0.0))
        return out

    def _ref(self, ref) -> list[str] | None:
        """``[kind, path]`` of a reference, noted for reading later."""
        if not ref:
            return None
        kind = KINDS.get(ref.group, ref.group.strip())
        self.leads.append((kind, ref.path))
        return [kind, ref.path]

    # ------------------------------------------------------------------ effects

    def _effect(self, root: Struct) -> dict[str, Any]:
        events = []
        for e in root["events"]:
            parts = []
            for p in e["parts"]:
                if "disabled for debugging" in p.option("flags") or not p["type"]:
                    continue
                parts.append(self._trim({
                    "is": self._ref(p["type"]), "at": p["location"], "to": p.get("secondary location (beams)", -1),
                    "flags": p["flags"], "in": p["create in"], "view": p.get("camera mode", 0),
                    "speed": _n(p["velocity bounds"]), "cone": _n(p["velocity cone angle"]),
                    "way": _n(p.get("velocity orientation (yaw, pitch)", (0.0, 0.0))),
                    "spin": _n(p["angular velocity bounds"]), "size": _n(p["radius modifier bounds"]),
                    "off": _turn(p.get("relative offset", (0.0, 0.0, 0.0))),
                    "face": _n(p.get("relative orientation (yaw, pitch)", (0.0, 0.0))),
                    "a": p["A scales values"], "b": p["B scales values"]}))
            systems = [self._system(s) for s in e["particle systems"] if s["particle"]]
            events.append(self._trim({
                "name": e["event name"], "flags": e["flags"], "skip": _n(e["skip fraction"]),
                "delay": _n(e["delay bounds"]), "time": _n(e["duration bounds"]), "parts": parts, "systems": systems}))
        out = {"flags": root["flags"], "loop": root["loop start event"],
               "places": [m["marker name"] for m in root["locations"]], "events": events,
               "sound": self._ref(root["looping sound"]) if root.get("looping sound") else None,
               "near": _n(root.get("always play distance", 0.0)), "far": _n(root.get("never play distance", 0.0))}
        rings = root.get("conical distribution")
        if rings is not None and len(rings):
            c = rings[0]
            out["cone"] = [c["yaw count"], c["pitch count"], _n(c["distribution exponent"]), _n(c["spread"])]
        return self._trim(out)

    @staticmethod
    def _trim(row: dict[str, Any]) -> dict[str, Any]:
        """Leaves out whatever says nothing."""
        def empty(v: Any) -> bool:
            return v is None or v == "" or v == [] or v == {} or (not isinstance(v, bool) and isinstance(v, (int, float)) and v == 0) \
                or (isinstance(v, list) and v and all(isinstance(x, (int, float)) and x == 0 for x in v))
        return {k: v for k, v in row.items() if not empty(v)}

    def _system(self, s: Struct) -> dict[str, Any]:
        emitters = []
        for e in s["emitters"]:
            motion = e["particle movement"]
            template = motion["template"]
            physics: dict[str, Any] = {}
            shared = TagFile(self.kit.read(name)).root if template and (name := f"tags/{template.path}.particle_physics") in self.kit.entries else None
            source = motion if len(motion["movements"]) or shared is None else shared
            for told in filter(None, (shared, motion)):  # what an effect does not say itself is as its template says
                for m in told["movements"]:
                    for p in m["parameters"]:
                        physics[f"{m.option('type')}{p['parameter id']}"] = prop(p["property"])
            flags = source["flags"]
            emitters.append(self._trim({
                "shape": e.option("emission shape"), "models": e.get("particle axis (for models)", 0),
                "axis": e.get("particle reference axis", 0), "reach": _n(e.get("bounding radius estimate", 0.0)),
                "uv": _n(e.get("uv scrolling", (0.0, 0.0))),
                "off": between(e["translational offset"]), "way": heading(e["relative direction"]),
                "radius": prop(e["emission radius"]), "angle": prop(e["emission angle"]),
                "axis_angle": prop(e.get("emission axis angle")),
                "count": prop(e["particle starting count"]), "most": prop(e["particle max count"]),
                "rate": prop(e["particle emission rate"]), "life": prop(e["particle lifespan"]),
                "moves": flags, "gravity": physics.get("physics0", 0.0) if flags & 1 else 0.0,
                "drag": physics.get("physics1", 0.0) if flags & 1 else 0.0,
                "spin_drag": physics.get("physics2", 0.0) if flags & 1 else 0.0,
                "bounce": [physics.get("collider0", 0.0), physics.get("collider1", 0.0)] if flags & 0b111110 else None,
                "pull": between(e["particle self-acceleration"]), "speed": prop(e["particle initial velocity"]),
                "turn": prop(e["particle rotation"]), "spin": prop(e["particle initial rotation rate"]),
                "size": prop(e["particle size"]), "scale": prop(e["particle scale"]),
                "tint": prop(e["particle tint"]), "alpha": prop(e["particle alpha"]),
                "black": prop(e["particle alpha black point"])}))
        return self._trim({
            "particle": self._ref(s["particle"])[1], "at": s["location"], "local": s["coordinate system"],
            "in": s["environment"], "view": s["camera mode"], "bias": s["sort bias"], "flags": s["flags"],
            "near": _n([s.get("near fade range", 0.0), s.get("near fade cutoff", 0.0)]),
            "lod": _n([s["LOD in distance"], s["LOD feather in delta"], s["LOD out distance"], s["LOD feather out delta"]]),
            "emitters": emitters})

    # ------------------------------------------------------------------ what particles look like

    def _material(self, method: Struct) -> dict[str, Any]:
        full = self.shaders.method(method)
        maps = {}
        for name, m in full["maps"].items():
            if name in ("base_map", "alpha_map", "palette", "vector_map", "tint_color"):
                maps[name] = m
                self.bitmaps.add(m["tex"])
        keep = {"opt": full["opt"], "maps": maps,
                "vals": {k: v for k, v in full["vals"].items() if not k.endswith("_map")}}
        if full["anim"]:
            keep["anim"] = full["anim"]
        if "layer" in full:
            keep["layer"] = full["layer"]
        return keep

    def sprites(self, path: str, first: int = 0, count: int = 0) -> tuple[list[list[float]], list[float]]:
        """The frames of a sprite sheet (left, top, width, height) and the pin and shape of the first:
        pin x, pin y as a share of the frame, and its width over its height in pixels."""
        if f"tags/{path}.bitmap" not in self.kit.entries:
            return [[0.0, 0.0, 1.0, 1.0]], [0.5, 0.5, 1.0]
        if path not in self._sprites:
            root = TagFile(self.kit.read(f"tags/{path}.bitmap")).root
            shape = root["bitmaps"][0]["width"] / root["bitmaps"][0]["height"] if len(root["bitmaps"]) else 1.0
            rows = []
            for q in root.get("sequences") or ():
                rows.append([(s["left"], s["top"], s["right"] - s["left"], s["bottom"] - s["top"],
                              *s["registration point"]) for s in q["sprites"]])
            if not any(rows):
                rows = [[(0.0, 0.0, 1.0, 1.0, 0.5, 0.5)]]
            self._sprites[path] = rows, shape
        rows, shape = self._sprites[path]
        chosen = [f for row in rows[first:first + max(count, 1)] for f in row] or next(r for r in rows if r)
        left, top, wide, high, x, y = chosen[0]
        return _n([f[:4] for f in chosen]), _n([x / wide, y / high, shape * wide / high])

    def _particle(self, root: Struct) -> dict[str, Any]:
        out = self._trim({
            "flags": root["main flags"], "looks": root["appearance flags"], "faces": root["particle billboard style"],
            "curve": _n(root["curvature"]), "edge": _n([root["angle fade range"], root["angle fade cutoff"]]),
            "near": _n([root.get("near fade range", 0.0), root.get("near fade cutoff", 0.0)]),
            "blur": _n([root.get(f"motion blur {k} scale", 0.0) for k in ("translation", "rotation", "aspect")]),
            "material": self._material(root["actual shader?"]), "aspect": prop(root["aspect ratio"]),
            "color": prop(root["color"]), "bright": prop(root["intensity"]), "alpha": prop(root["alpha"]),
            "plays": root["animation flags"], "frame": prop(root["frame index"]), "rate": prop(root["animation rate"]),
            "palette": prop(root["palette animation"]), "with": self._ref(root.get("attached effect")),
            "hits": self._ref(root.get("collision effect")), "dies": self._ref(root.get("death effect")),
            "more": [self._trim({"is": self._ref(a["type"]), "when": a["trigger"], "skip": _n(a.get("skip fraction", 0)),
                                 "a": _input(a, "primary scale"), "b": _input(a, "secondary scale")})
                     for a in root.get("attachments") or () if a["type"]]})
        base = out["material"]["maps"].get("base_map")
        if base:
            out["frames"], (x, y, shape) = self.sprites(base["tex"], max(0, root["first sequence index"]), root["sequence count"])
            # The square a particle covers reaches its size to either side; a longer picture keeps its
            # long side and is pinned where the artist put it.
            wide, high = (2.0, 2.0 / shape) if shape > 1 else (2.0 * shape, 2.0)
            dx, dy = root["center offset"]
            out["quad"] = _n([(dx - x) * wide, (dy - y) * high, wide, high])
        if root.get("Model"):
            out["model"] = self._shape(root["Model"].path)
        return out

    def _shape(self, path: str) -> list[dict[str, Any]]:
        """The little models debris and shell casings are: points, texture places, normals and triangles."""
        import numpy as np
        root = TagFile(self.kit.read(f"tags/{path}.particle_model")).root["render geometry"]
        box = root["compression info"][0] if len(root["compression info"]) else None
        out = []
        for mesh in root["per mesh temporary"]:
            raw = mesh["raw vertices"].array()
            at, uv = np.asarray(raw["position"], float).reshape(-1, 3), np.asarray(raw["texcoord"], float).reshape(-1, 2)
            if box is not None:
                a, b = box["position bounds 0"], box["position bounds 1"]
                low, high = np.array([a[0], a[2], b[1]]), np.array([a[1], b[0], b[2]])
                if at.size and at.min() >= -1e-3 and at.max() <= 1.001 and (high > low).any():
                    at = at * (high - low) + low
                t0, t1 = box["texcoord bounds 0"], box["texcoord bounds 1"]
                if uv.size and (t0[1] - t0[0] or t1[1] - t1[0]):
                    uv = uv * [t0[1] - t0[0], t1[1] - t1[0]] + [t0[0], t1[0]]
            normal = np.asarray(raw["normal"], float).reshape(-1, 3)
            index = [w["word"] & 0xFFFF for w in mesh["raw indices"]]
            strips = "indices are triangle strips" in mesh.option("flags")
            tri = []
            if strips:
                for i in range(len(index) - 2):
                    a, b, c = index[i:i + 3]
                    if 0xFFFF in (a, b, c) or a == b or b == c or a == c:
                        continue
                    tri += [a, b, c] if i % 2 == 0 else [b, a, c]
            else:
                tri = index
            turned = np.stack([-at[:, 1], at[:, 2], -at[:, 0]], 1)
            faces = np.stack([-normal[:, 1], normal[:, 2], -normal[:, 0]], 1)
            out.append({"at": np.round(turned, 5).ravel().tolist(), "uv": np.round(uv, 5).ravel().tolist(),
                        "n": np.round(faces, 3).ravel().tolist(), "tri": tri})
        return out

    # ------------------------------------------------------------------ ribbons, glows and beams

    def _contrail_system(self, root: Struct) -> dict[str, Any]:
        return {"trails": [self._trim({
            "name": c["contrail name"], "looks": c["appearance flags"], "shape": c["profile shape"],
            "sides": c["number of n-gon sides"], "origin": _n([c["origin fade range"], c["origin fade cutoff"]]),
            "edge": _n([c["edge fade range"], c["edge fade cutoff"]]),
            "lod": _n([c["lod in distance"], c["lod feather in distance"], c["lod out distance"], c["lod feather out distance"]]),
            "rate": prop(c["emission rate"]), "life": prop(c["profile lifespan"]),
            "pull": between(c["profile self acceleration"]), "size": prop(c["profile size"]),
            "off": between(c["profile offset"], None), "turn": prop(c["profile rotation"]),
            "spin": prop(c["profile rotation rate"]), "material": self._material(c["actual shader?"]),
            "tile": _n(c["uv tiling"]), "scroll": _n(c["uv scrolling"]), "color": prop(c["profile color"]),
            "alpha": prop(c["profile alpha"]), "alpha2": prop(c.get("profile secondary alpha")) if "profile secondary alpha" in c else 1.0,
            "black": prop(c["profile black point"]), "palette": prop(c["profile palette"]),
            "bright": prop(c["profile intensity"])}) for c in root["contrails"]]}

    def _light_volume_system(self, root: Struct) -> dict[str, Any]:
        return {"volumes": [self._trim({
            "name": v["light_volume name"], "ratio": _n(v.get("brightness ratio", 1.0)), "looks": v["appearance flags"], "material": self._material(v["actual shader?"]),
            "length": prop(v["length"]), "off": prop(v["offset"]), "density": prop(v["profile_density"]),
            "step": prop(v["profile_length"]), "size": prop(v["profile_thickness"]), "color": prop(v["profile_color"]),
            "alpha": prop(v["profile_alpha"]), "bright": prop(v["profile_intensity"])}) for v in root["light_volumes"]]}

    def _beam_system(self, root: Struct) -> dict[str, Any]:
        return {"beams": [self._trim({
            "name": b["beam name"], "looks": b["appearance flags"], "shape": b["profile shape"],
            "sides": b["number of n-gon sides"], "material": self._material(b["actual shader?"]),
            "tile": _n(b["uv tiling"]), "scroll": _n(b["uv scrolling"]),
            "origin": _n([b["origin fade range"], b["origin fade cutoff"]]),
            "edge": _n([b["edge fade range"], b["edge fade cutoff"]]), "length": prop(b["length"]),
            "off": prop(b["offset"]), "density": prop(b["profile_density"]),
            "shift": between(b["profile_offset"], None), "turn": prop(b["profile_rotation"]),
            "size": prop(b["profile_thickness"]), "color": prop(b["profile_color"]), "alpha": prop(b["profile_alpha"]),
            "black": prop(b["profile_black_point"]), "palette": prop(b["profile_palette"]),
            "bright": prop(b["profile_intensity"])}) for b in root["beams"]]}

    def _decal_system(self, root: Struct) -> dict[str, Any]:
        marks = []
        for d in root["decals"]:
            material = self._material(d["actual shader?"])
            base = material["maps"].get("base_map")
            marks.append(self._trim({
                "name": d["decal name"], "flags": d["flags"], "material": material,
                "frames": self.sprites(base["tex"], 0, 64)[0] if base else None,
                "size": _n(d["radius"]), "fade": _n(d["decay time"]), "life": _n(d["lifespan"]),
                "clamp": _n(d["clamp angle"]), "cull": _n(d["cull angle"])}))
        return self._trim({"flags": root["flags"], "most": root["max overlapping"], "over": _n(root["overlapping threshold"]),
                           "far": _n(root.get("distance fade range", 0.0)), "marks": marks})

    def _light(self, root: Struct) -> dict[str, Any]:
        gel = root["gel bitmap"].path if root["gel bitmap"] else ""
        if gel == FLASHLIGHT:
            self.bitmaps.add(gel)
        return self._trim({
            "gel": gel if gel == FLASHLIGHT else "",
            "flags": root["flags"], "cone": root["type"], "reach": _n(root["maximum distance"]),
            "wide": _n(root["frustum near width"]), "high": _n(root["frustum height scale"]),
            "fov": _n(root["frustum field of view"]), "color": prop(root["color"]), "bright": prop(root["intensity"]),
            "soft": _n(root["distance diffusion"]), "life": _n(root["destroy light after"])})

    def _lens_flare(self, root: Struct) -> dict[str, Any]:
        rays = []

        def animation(node: Struct) -> Any:
            """The one function kept somewhere inside a flare's animation row."""
            while "data" not in node:
                node = node[next(k for k in ("function", "lens flare color mapping", "color animation") if k in node)]
            return curve(node["data"])

        def shape(r: Struct) -> dict[str, Any]:
            if "radius curve" in r:
                return {"radius": animation(r["radius curve"]), "wide": animation(r["scale curve X"]),
                        "high": animation(r["scale curve Y"]), "bright": animation(r["brightness curve"])}
            # The older kind goes in a straight line from one value to the other.
            line = lambda v: {"lo": _n(v[0]), "hi": _n(v[1]), "f": {"t": "id"}} if v[0] != v[1] else _n(v[0])  # noqa: E731
            return {"radius": line(r["radius"]), "wide": 1.0, "high": 1.0, "bright": line(r["brightness"])}
        for r in root["reflections"]:
            if "disabled for debugging" in r.option("flags"):
                continue
            over = r.get("bitmapOverride")
            if over:
                self.bitmaps.add(over.path)
            rays.append(self._trim({
                "flags": r["flags"], "image": r["bitmap index"], "tex": over.path if over else None,
                "turn": _n(r["rotation offset"]), "along": _n(r.get("axis offset", 0.0)),
                "between": _n(r.get("offset bounds", (0.0, 0.0))), **shape(r),
                "color": _n(r["color"]), "mod": _n(r["modulation factor"]), "tint": _n(r["tint power"])}))
        if root["bitmap"]:
            self.bitmaps.add(root["bitmap"].path)

        def ages(name: str) -> Any:
            rows = root.get(name) or ()
            return next((animation(row) for row in rows), None)
        return self._trim({
            "tex": root["bitmap"].path if root["bitmap"] else None, "flags": root["flags"],
            "falls": _n([root["falloff angle"], root["cutoff angle"]]), "shape": root["falloff function"],
            "near": _n([root.get("near fade begin distance", 0.0), root.get("near fade end distance", 0.0)]),
            "far": _n([root["near fade distance"], root["far fade distance"]]), "rays": rays,
            "blinks": root["animation flags"], "time": ages("time brightness"), "with": ages("brightness"), "age": ages("age brightness"),
            "with_color": ages("color"), "with_turn": ages("rotation"), "time_color": ages("time color"), "age_color": ages("age color"),
            "time_turn": ages("time rotation"), "age_turn": ages("age rotation")})

    def _area_screen_effect(self, root: Struct) -> dict[str, Any]:
        return {"screens": [self._trim({
            "flags": s.get("flags", 0), "reach": _n(s["maximum distance"]), "far": curve(s["distance falloff"]["Mapping"]["data"]),
            "life": _n(s["lifetime"]), "time": curve(s["time falloff"]["Mapping"]["data"]),
            "angle": curve(s["angle falloff"]["Mapping"]["data"]), "exposure": _n(s["exposure boost"]),
            "hue": _n([s["hue left"], s["hue right"]]), "saturate": _n([s["saturation"], s["desaturation"]]),
            "contrast": _n(s["contrast enhance"]), "gamma": _n([s["gamma enhance"], s["gamma reduce"]]),
            "filter": _n(s["color filter"]), "floor": _n(s["color floor"])}) for s in root["screen effects"]]}

    def _material_effects(self, root: Struct) -> dict[str, Any]:
        """What a thing does on each surface: rows of ``[material, kind, path, kind, path]`` per action."""
        out = []
        for e in root["effects"]:
            rows: dict[str, list] = {}
            for block in ("effects", "sounds"):
                for r in e[block]:
                    first, second = self._ref(r["tag (effect or sound)"]), self._ref(r["secondary tag (effect or sound)"])
                    if first or second:
                        rows.setdefault(r["material name"], []).append([x for x in (first, second) if x])
            out.append(rows)
        return {"actions": out}


def write(effects: Effects, out: Path) -> int:
    """Writes every effect that was read; returns the number of files."""
    for (kind, path), data in effects.done.items():
        target = out / "effects" / f"{path}.{kind}.json"
        target.parent.mkdir(parents=True, exist_ok=True)
        text = json.dumps(data, separators=(",", ":"))
        if not target.exists() or target.read_text(encoding="utf-8") != text:
            target.write_text(text, encoding="utf-8")
    return len(effects.done)
