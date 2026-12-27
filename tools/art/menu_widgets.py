"""Draws the buttons, sliders and boxes of Minecraft's menus to go with Halo's: our own pictures, no one else's.

    python3 tools/art/menu_widgets.py

Every picture is drawn four times as fine as Minecraft's own; the ``.mcmeta`` next to it keeps its size on screen.
"""
from __future__ import annotations

import json
from pathlib import Path

import numpy as np
from PIL import Image

OUT = Path(__file__).resolve().parents[2] / "fabric/src/main/resources/assets/minecraft/textures/gui"
FINE = 4
ICE, NAVY, DEEP, GOLD, PALE = (106, 141, 188), (16, 27, 50), (8, 13, 26), (242, 157, 40), (209, 218, 239)


def sheet(wide: int, high: int) -> np.ndarray:
    return np.zeros((high * FINE, wide * FINE, 4), float)


def lay(on: np.ndarray, x0: float, y0: float, x1: float, y1: float, colour, top: float, bottom: float | None = None) -> None:
    """A rectangle over what is there; its strength may change from top to bottom. Places are in the game's pixels."""
    a, b, c, d = (round(v * FINE) for v in (x0, y0, x1, y1))
    if c <= a or d <= b:
        return
    bottom = top if bottom is None else bottom
    alpha = np.linspace(top, bottom, d - b)[:, None, None]
    under = on[b:d, a:c]
    whole = alpha + under[..., 3:] * (1 - alpha)
    under[..., :3] = (np.array(colour) * alpha + under[..., :3] * under[..., 3:] * (1 - alpha)) / np.maximum(whole, 1e-6)
    under[..., 3:] = whole


def frame(on: np.ndarray, colour, alpha: float, thick: float = 0.5) -> None:
    high, wide = on.shape[0] / FINE, on.shape[1] / FINE
    lay(on, 0, 0, wide, thick, colour, alpha)
    lay(on, 0, high - thick, wide, high, colour, alpha)
    lay(on, 0, thick, thick, high - thick, colour, alpha)
    lay(on, wide - thick, thick, wide, high - thick, colour, alpha)


def save(name: str, on: np.ndarray, border=None) -> None:
    path = OUT / f"{name}.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    out = on.copy()
    out[..., 3] *= 255
    Image.fromarray(np.rint(np.clip(out, 0, 255)).astype(np.uint8), "RGBA").save(path, optimize=True)
    if border is not None:
        size = {"width": on.shape[1] // FINE, "height": on.shape[0] // FINE}
        text = {"gui": {"scaling": {"type": "nine_slice", **size, "border": border, "stretch_inner": True}}}
        path.with_suffix(".png.mcmeta").write_text(json.dumps(text, indent=2) + "\n")


def button(state: str) -> np.ndarray:
    on = sheet(40, 20)
    if state == "chosen":
        lay(on, 0, 0, 40, 20, DEEP, 0.72)
        lay(on, 0, 0, 40, 20, GOLD, 0.20, 0.34)
        frame(on, GOLD, 0.85)
        lay(on, 0, 0, 1.25, 20, GOLD, 1.0)
    elif state == "off":
        lay(on, 0, 0, 40, 20, DEEP, 0.45)
        frame(on, ICE, 0.16)
    else:
        lay(on, 0, 0, 40, 20, NAVY, 0.78, 0.88)
        lay(on, 0, 0, 40, 9, ICE, 0.10, 0.02)
        frame(on, ICE, 0.42)
        lay(on, 0, 0, 1.25, 20, ICE, 0.75)
    return on


def field(chosen: bool) -> np.ndarray:
    on = sheet(40, 20)
    lay(on, 0, 0, 40, 20, DEEP, 0.80, 0.70)
    frame(on, GOLD if chosen else ICE, 0.9 if chosen else 0.42)
    return on


def handle(chosen: bool) -> np.ndarray:
    on = sheet(8, 20)
    lay(on, 1, 0, 7, 20, DEEP, 0.9)
    lay(on, 1.5, 0.5, 6.5, 19.5, GOLD if chosen else ICE, 0.95, 0.7)
    lay(on, 3.5, 5, 4.5, 15, DEEP, 0.55)
    return on


def box(ticked: bool, chosen: bool) -> np.ndarray:
    on = sheet(20, 20)
    lay(on, 0, 0, 20, 20, DEEP, 0.75)
    frame(on, GOLD if chosen else ICE, 0.9 if chosen else 0.5, 0.75)
    if ticked:
        lay(on, 5, 5, 15, 15, GOLD if chosen else PALE, 0.95, 0.8)
    return on


def tab(picked: bool, chosen: bool) -> np.ndarray:
    on = sheet(40, 24)
    lay(on, 0, 0 if picked else 3, 40, 24, NAVY if picked else DEEP, 0.85 if picked else 0.6, 0.7 if picked else 0.5)
    line = GOLD if picked or chosen else ICE
    lay(on, 0, 0 if picked else 3, 40, 1.25 if picked else 3.5, line, 0.95 if picked else 0.5)
    return on


def lock(shut: bool, state: str) -> np.ndarray:
    on = button(state)[:, :20 * FINE]
    colour, alpha = (PALE, 0.95) if state != "off" else (ICE, 0.35)
    lay(on, 5.5, 9, 14.5, 15.5, colour, alpha)
    lay(on, 7, 5, 8.25, 9, colour, alpha)
    lay(on, 11.75, 5 if shut else 3.5, 13, 9 if shut else 6.5, colour, alpha)
    lay(on, 7, 4 if shut else 3, 13, 5.25 if shut else 4.25, colour, alpha)
    return on


def main() -> None:
    for name in ("button", "realms_button"):
        save(f"sprites/widget/{name}", button("plain"), 2)
        save(f"sprites/widget/{name}_highlighted", button("chosen"), 2)
        save(f"sprites/widget/{name}_disabled", button("off"), 1)
    for chosen, end in ((False, ""), (True, "_highlighted")):
        save(f"sprites/widget/slider{end}", field(chosen), 1)
        save(f"sprites/widget/text_field{end}", field(chosen), 1)
        save(f"sprites/widget/slider_handle{end}", handle(chosen), 2)
        save(f"sprites/widget/checkbox{end}", box(False, chosen))
        save(f"sprites/widget/checkbox_selected{end}", box(True, chosen))
        edge = {"left": 2, "top": 2, "right": 2, "bottom": 0}
        save(f"sprites/widget/tab{end}", tab(False, chosen), edge)
        save(f"sprites/widget/tab_selected{end}", tab(True, chosen), edge)
    for shut, name in ((True, "locked_button"), (False, "unlocked_button")):
        for state, end in (("plain", ""), ("chosen", "_highlighted"), ("off", "_disabled")):
            save(f"sprites/widget/{name}{end}", lock(shut, state))
    bar = sheet(6, 32)
    lay(bar, 1, 0, 5, 32, ICE, 0.75)
    save("sprites/widget/scroller", bar, 1)
    rail = sheet(6, 32)
    lay(rail, 1, 0, 5, 32, DEEP, 0.7)
    save("sprites/widget/scroller_background", rail, 1)
    popup = sheet(236, 34)
    lay(popup, 0, 0, 236, 34, NAVY, 0.97, 0.98)
    frame(popup, ICE, 0.6, 0.75)
    save("sprites/popup/background", popup, 6)
    for world in ("", "inworld_"):
        for name, rows in (("header_separator", (1, 2)), ("footer_separator", (0, 1))):
            line = sheet(32, 2)
            lay(line, 0, rows[0], 32, rows[1], ICE, 0.45)
            save(f"{world}{name}", line)
    whole = sheet(16, 16)
    lay(whole, 0, 0, 16, 16, DEEP, 0.30)
    save("menu_background", whole)
    lists = sheet(16, 16)
    lay(lists, 0, 0, 16, 16, DEEP, 0.55)
    save("menu_list_background", lists)


if __name__ == "__main__":
    main()
