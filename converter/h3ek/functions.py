"""Halo tag functions: the little curves that drive glow, scrolling, ammo digits and rank tints.

A function is a 32-byte header and up to two curves. The header holds the output range (two floats)
or up to four colours; the curve turns the input (time, or a named object value such as
``shield_intensity``) into a 0..1 position inside that range. The second curve is only used when a
range input is named: the output then slides between the two curves.

``decode`` gives a small JSON form the game evaluates every frame; ``constant`` folds the common
fixed case; ``evaluate`` is the reference implementation the tests and previews use.
"""
from __future__ import annotations

import math
import struct
from typing import Any

HEADER = 32
IDENTITY, CONSTANT, TRANSITION, PERIODIC, LINEAR, LINEAR_KEY, MULTI_LINEAR, SPLINE, CURVES, EXPONENT = range(10)
HAS_RANGE, CLAMPED, EXCLUDES = 1, 4, 8
#: Which of the four stored colours each colour count uses.
COLOUR_SLOTS = {1: (0,), 2: (0, 3), 3: (0, 1, 3), 4: (0, 1, 2, 3)}


def _colour(raw: bytes) -> list[float]:
    b, g, r, a = raw
    return [round(r / 255.0, 5), round(g / 255.0, 5), round(b / 255.0, 5)] + ([round(a / 255.0, 5)] if a else [])


def _shift(k: list[float], start: float, width: float) -> list[float]:
    """A cubic in (x - start) / width, rewritten as a cubic in x."""
    a, b, c, d = k
    a, b, c = a / width ** 3, b / width ** 2, c / width
    return [a, b - 3 * a * start, c - 2 * b * start + 3 * a * start ** 2,
            d - c * start + b * start ** 2 - a * start ** 3]


def _curve(kind: int, raw: bytes) -> dict[str, Any]:
    f = lambda at, n=1: [round(v, 6) for v in struct.unpack_from(f"<{n}f", raw, at)]  # noqa: E731
    if kind == CONSTANT:
        return {"t": "const", "v": 0.0}
    if kind == IDENTITY:
        return {"t": "id"}
    if kind == TRANSITION:
        return {"t": "trans", "k": raw[0], "r": f(4, 2)}
    if kind == PERIODIC:
        return {"t": "wave", "k": raw[0], "w": f(4, 4)}
    if kind == EXPONENT:
        return {"t": "pow", "p": f(0, 3)}
    if kind == LINEAR:
        return {"t": "seg", "s": [[3.4e38, *f(0, 2)]]}
    if kind == SPLINE:
        return {"t": "seg", "s": [[3.4e38, *f(0, 4)]]}
    if kind == CURVES:
        count, at, segments = struct.unpack_from("<i", raw, 0)[0], 4, []
        for _ in range(count):
            shape = raw[at]
            if shape == 7:
                end, *k = struct.unpack_from("<5f", raw, at + 4)
                at += 24
            elif shape == 4:
                end, *k = struct.unpack_from("<3f", raw, at + 4)
                at += 16
            elif shape == 3 or shape == 1:
                end, *k = struct.unpack_from("<2f", raw, at + 4)
                at += 12
            elif shape == 10:
                end, *k, start, stop, _speed = struct.unpack_from("<8f", raw, at + 4)
                k = _shift(k, start, stop - start)
                at += 36
            else:
                raise ValueError(f"unknown curve segment {shape}")
            segments.append([float(f"{end:.7g}"), *(float(f"{v:.8g}") for v in k)])
        return {"t": "seg", "s": segments}
    raise ValueError(f"unknown function type {kind}")


def _curves_end(raw: bytes) -> int:
    """How many bytes a curve made of segments takes."""
    at = 4
    for _ in range(struct.unpack_from("<i", raw, 0)[0]):
        at += {7: 24, 4: 16, 3: 12, 1: 12, 10: 36}[raw[at]]
    return at


def decode(data: bytes) -> dict[str, Any]:
    """``{"lo","hi"}`` or ``{"c":[colours]}`` plus the curve ``f`` and, when ranged, ``g``."""
    kind, flags, colours = data[0], data[1], data[2]
    out: dict[str, Any] = {}
    if colours:
        out["c"] = [_colour(data[4 + 4 * i:8 + 4 * i]) for i in COLOUR_SLOTS[min(colours, 4)]]
    else:
        out["lo"], out["hi"] = (round(v, 6) for v in struct.unpack_from("<2f", data, 4))
    # The size covers both curves when there are two, one right after the other; whatever follows
    # only serves the editor.
    size = struct.unpack_from("<I", data, 28)[0]
    body = data[HEADER:]
    out["f"] = _curve(kind, body)
    if flags & HAS_RANGE and kind != CONSTANT and size:
        out["g"] = _curve(kind, body[_curves_end(body) if kind == CURVES else size // 2:])
    elif flags & HAS_RANGE and kind == CONSTANT:
        out["g"] = {"t": "const", "v": 1.0}
    if flags & CLAMPED:
        out["clamp"] = 1
    if flags & EXCLUDES:
        low, high = struct.unpack_from("<2f", data, 20)
        if high > low:
            out["skip"] = [round(low, 6), round(high, 6)]
    return out


def constant(function: dict[str, Any], ranged: bool = False) -> float | list[float] | None:
    """The fixed value of a function that does not move, or None."""
    if function["f"]["t"] != "const" or (ranged and "g" in function):
        return None
    return function["c"][0] if "c" in function else function["lo"]


def wave(kind: int, x: float) -> float:
    """Halo's periodic shapes over one unit of input."""
    f = x - math.floor(x)
    turn = 2 * math.pi * f
    if kind == 0:
        return 1.0
    if kind == 1:
        return 0.0
    if kind in (2, 3):
        return 0.5 * (math.cos(turn) + 1.0)
    if kind in (4, 5):
        return 2.0 * f if f < 0.5 else 2.0 - 2.0 * f
    if kind == 8:
        n = 2.0 ** f * 10000.0
        return n - math.floor(n)
    if kind == 9:
        return 0.5 * (math.cos(turn / 4) * math.sin(turn / 2) + math.cos(turn / 7) * math.cos(4 * turn)
                      + math.sin(turn / 4) * math.cos(7 * turn)) + 1.0
    if kind == 10:
        return 0.5 * (math.cos(turn) * math.sin(turn / 2) + 0.5 * math.cos(turn / 7) * math.cos(4 * turn)
                      + 0.5 * math.sin(turn / 4) * math.cos(7 * turn)) + 1.0
    return f


def curve_value(curve: dict[str, Any], x: float) -> float:
    kind = curve["t"]
    if kind == "const":
        return curve["v"]
    if kind == "id":
        return x
    if kind == "trans":
        k, (lo, hi) = curve["k"], curve["r"]
        t = max(0.0, min(1.0, x))
        shaped = (t, t ** 0.5, t ** 0.25, t * t, t ** 4, 0.5 - 0.5 * math.cos(math.pi * t), 0.0, 1.0)[k if k < 8 else 0]
        return lo + (hi - lo) * shaped
    if kind == "wave":
        frequency, phase, lo, hi = curve["w"]
        return lo + (hi - lo) * wave(curve["k"], x * frequency + phase)
    if kind == "pow":
        lo, hi, p = curve["p"]
        return lo + (hi - lo) * max(x, 0.0) ** p
    for end, *k in curve["s"]:
        if x <= end:
            break
    value = 0.0
    for c in k:
        value = value * x + c
    return value


def _shaped(function: dict[str, Any], curve: dict[str, Any], x: float) -> float:
    v = curve_value(curve, x)
    if "skip" in function and v > function["skip"][0]:
        v += function["skip"][1] - function["skip"][0]
    return max(0.0, min(1.0, v)) if "clamp" in function else v


def evaluate(function: dict[str, Any], x: float, r: float = 0.0) -> float | list[float]:
    v = _shaped(function, function["f"], x)
    if "g" in function:
        v += (_shaped(function, function["g"], x) - v) * r
    if "c" in function:
        colours = function["c"]
        if len(colours) == 1:
            return colours[0]
        p = max(0.0, min(1.0, v)) * (len(colours) - 1)
        i = min(int(p), len(colours) - 2)
        return [a + (b - a) * (p - i) for a, b in zip(colours[i], colours[i + 1])]
    return function["lo"] + (function["hi"] - function["lo"]) * v
