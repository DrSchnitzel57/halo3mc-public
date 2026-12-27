"""Halo's own menus: where everything of a screen stands, what it says, its colours and how it comes and goes.

Templates are folded in, so ``screens.json`` holds finished screens. Places are in the 720 lines Halo lays its
screens out on, as left, top, right, bottom from the screen's own corner; times are in seconds.
"""
from __future__ import annotations

from typing import Any

from converter.h3ek.hud import sprites
from converter.h3ek.tagfile import Struct, TagFile

UI = "ui/halox/"
#: Ours -> Halo's screen.
SCREENS = {
    "main": UI + "main_menu/main_menu", "loading": UI + "campaign/campaign_loading", "custom": UI + "pregame_lobby/pregame_lobby_multiplayer",
    "campaign": UI + "pregame_lobby/pregame_lobby_campaign", "matchmaking": UI + "pregame_lobby/pregame_lobby_matchmaking",
    "editor": UI + "pregame_lobby/pregame_lobby_mapeditor", "theater": UI + "pregame_lobby/pregame_lobby_theater",
    "after": UI + "postgame_lobby/postgame_lobby", "select": UI + "pregame_lobby/selection/pregame_selection", "dialog": UI + "dialog/dialog",
}
#: Words that go with no screen of these.
WORDS = {"network": UI + "in_progress/strings", "multiplayer": "ui/halox/game_options/strings"}
_KINDS = {"scn3": "gui_screen_widget_definition", "grup": "gui_group_widget_definition", "lst3": "gui_list_widget_definition",
          "txt3": "gui_text_widget_definition", "bmp3": "gui_bitmap_widget_definition", "skn3": "gui_skin_definition",
          "wacd": "gui_widget_animation_collection_definition", "wgan": "gui_widget_animation_definition",
          "wclr": "gui_widget_color_animation_definition", "wpos": "gui_widget_position_animation_definition",
          "wrot": "gui_widget_rotation_animation_definition", "wscl": "gui_widget_scale_animation_definition",
          "unic": "multilingual_unicode_string_list", "bkey": "gui_button_key_definition", "dsrc": "gui_datasource_definition"}
_FONTS = ("terminal", "body_text", "title", "super_large", "large_body_text", "split_screen_hud_message", "full_screen_hud_message",
          "english_body_text", "hud_number", "subtitle", "main_menu")
_ANCHORS = ("", "", "t", "b", "l", "r", "tl", "tr", "br", "bl")
_MOVES = {"color animation": ("colour", "color"), "position animation": ("move", "position"), "scale animation": ("scale", "scale factor")}


def _n(v) -> Any:
    return [_n(x) for x in v] if isinstance(v, (tuple, list)) else round(float(v), 5)


class Screens:
    """Reads screens and what they are made of; ``bitmaps`` collects the pictures they need."""

    def __init__(self, kit) -> None:
        self.kit = kit
        self.bitmaps: set[str] = set()
        self._read: dict[str, Struct | None] = {}
        self._motions: dict[str, dict[str, Any]] = {}
        #: Every way things come and go, once; a widget holds its number, from 1.
        self.sets: list[dict[str, Any]] = []

    def _tag(self, ref, kind: str = "") -> Struct | None:
        path = getattr(ref, "path", ref) or ""
        kind = _KINDS.get(getattr(ref, "group", ""), kind) if not kind else kind
        name = f"tags/{path}.{kind}"
        if name not in self._read:
            self._read[name] = TagFile(self.kit.read(name)).root if path and name in self.kit.entries else None
        return self._read[name]

    # ------------------------------------------------------------------ words

    def words(self, ref) -> dict[str, str]:
        root = self._tag(ref, "multilingual_unicode_string_list")
        if root is None:
            return {}
        data, out = bytes(root["string data utf8"]), {}
        for row in root["string references"]:
            at = next((row[k] for k in row.keys() if "nglish" in k), -1)
            if at >= 0:
                out[row["string id"]] = data[at:data.index(b"\0", at)].decode("utf-8", "replace")
        return out

    # ------------------------------------------------------------------ movement

    def _motion(self, ref) -> dict[str, Any]:
        path = ref.path
        if path not in self._motions:
            root, out = self._tag(ref, "gui_widget_animation_definition"), {}
            for field, (name, value) in _MOVES.items() if root is not None else ():
                keys = self._tag(root[field]) if root[field] and root[field].path else None
                if keys is None:
                    continue
                rows = [[round(k["time offset"] / 1000, 3), *_n(k[value] if isinstance(k[value], (tuple, list)) else [k[value]])]
                        for k in keys["keyframes"]]
                if rows:
                    out[name] = {"keys": rows, **({"loops": keys["flags"]} if keys["flags"] else {})}
            self._motions[path] = out
        return self._motions[path]

    def _motion_set(self, ref) -> dict[str, Any]:
        root = self._tag(ref) if ref and ref.path else None
        out = {}
        for state in root.keys() if root is not None else ():
            own = root[state]
            if getattr(own, "path", ""):
                if moves := self._motion(own):
                    out[state.replace("transition-", "").replace("ambient-", "")] = moves
        return out

    # ------------------------------------------------------------------ pieces

    @staticmethod
    def _fold(own: Struct, base: Struct | None) -> dict[str, Any]:
        """What a widget says for itself, and what it leaves to its template."""
        out = {}
        for k in own.keys():
            v = own[k]
            empty = v in (0, "", None, 0.0) or isinstance(v, tuple) and not any(v) or hasattr(v, "path") and not v.path \
                or hasattr(v, "__len__") and not isinstance(v, (str, bytes, tuple)) and not hasattr(v, "path") and not len(v)
            out[k] = base[k] if empty and base is not None and k in base else v
        if base is not None and not out.get("flags", 0) & 2:
            out["flags"] = out.get("flags", 0) | base["flags"]
        return out

    def _common(self, w: dict[str, Any], kind: str) -> dict[str, Any]:
        top, left, bottom, right = (float(v) for v in w["bounds 720p"])
        out = {"kind": kind, "name": w.get("name", ""), "box": _n((left, top, right, bottom)), "flags": w.get("flags", 0),
               "anchor": _ANCHORS[w.get("scaled positioning", 0)], "depth": w.get("render depth bias", 0)}
        if moves := self._motion_set(w.get("animation collection")):
            if moves not in self.sets:
                self.sets.append(moves)
            out["moves"] = self.sets.index(moves) + 1
        return {k: v for k, v in out.items() if v not in ("", 0)}

    def _text(self, own: Struct) -> dict[str, Any]:
        w = self._fold(own, self._tag(own.get("template reference")))
        colour = w.get("text color preset")
        out = {**self._common(w, "text"), "says": w.get("value identifier"), "from": w.get("value override list"), "font": _FONTS[w.get("custom font", 1)]
               if 0 <= w.get("custom font", 1) < len(_FONTS) else "body_text", "colour": colour}
        return {k: v for k, v in out.items() if v not in ("", None)}

    def _bitmap(self, own: Struct) -> dict[str, Any]:
        w = self._fold(own, self._tag(own.get("template reference")))
        path = getattr(w.get("bitmap tag"), "path", "")
        if path:
            self.bitmaps.add(path)
        out = {**self._common(w, "picture"), "tex": path, "blend": w.get("bitmap blend method"), "sequence": w.get("initial sprite sequence"),
               "frame": w.get("initial_sprite frame"), "from": w.get("value override list"), "says": w.get("value identifier")}
        return {k: v for k, v in out.items() if v not in ("", None) and (v != 0 or k == "blend")}

    def _skin(self, ref) -> list[dict[str, Any]]:
        root = self._tag(ref)
        return [] if root is None else self._pieces(root["text blocks"], root["bitmap blocks"])

    def _pieces(self, texts, bitmaps) -> list[dict[str, Any]]:
        return [self._bitmap(b) for b in bitmaps] + [self._text(t) for t in texts]

    def _list(self, own: Struct) -> dict[str, Any]:
        base = self._tag(own["template reference"])
        w = self._fold(own, base)
        # A list that places any of its items places them all.
        items = own["items"] if base is None or any(any(i["bounds 720p"]) for i in own["items"]) else base["items"]
        rows = [_n((i["bounds 720p"][1], i["bounds 720p"][0])) for i in items]
        return {**self._common(w, "list"), "of": w["datasource name"], "rows": rows, "skin": self._skin(w["skin"])}

    def _group(self, own: Struct) -> dict[str, Any]:
        base = self._tag(own["template reference"]) if "template reference" in own else None
        w = self._fold(own, None if base is None else base)
        out = self._common(w, "group")
        pieces, lists = [], []
        for g in (base, own):
            if g is not None:
                pieces += self._pieces(g["text items"], g["bitmaps"])
                lists += [self._list(x) for x in g["list"]]
        return {**out, "pieces": pieces, "lists": lists}

    def screen(self, path: str) -> dict[str, Any]:
        own = self._tag(path, "gui_screen_widget_definition")
        base = self._tag(own["screen template"])
        w = self._fold(own, base)
        words = {**(self.words(base["string list"]) if base is not None else {}), **self.words(w["string list"])}
        keys = {}
        for k in w["button key(s)"]:
            root = self._tag(k["definition"])
            if root is not None:
                keys[k["definition"].path.rsplit("/", 1)[-1]] = {**self._common(self._fold(root, None), "group"),
                                                                 "pieces": self._pieces(root["text items"] if "text items" in root else (),
                                                                                        root["bitmaps"] if "bitmaps" in root else ()),
                                                                 "words": self.words(root["string list"]) if "string list" in root else {}}
        groups = [self._group(g) for g in w["groups"]]
        return {**self._common(w, "screen"), "groups": groups, "words": words, "keys": keys, "first_key": w["initial button key name"]}


def export_screens(kit) -> tuple[dict[str, Any], set[str]]:
    read = Screens(kit)
    shared = TagFile(kit.read("tags/ui/ui_shared_globals.user_interface_shared_globals_definition")).root
    colours = {c["name"]: _n(c["color"]) for c in shared["color presets"]}
    sounds = TagFile(kit.read("tags/ui/default_sounds.user_interface_sounds_definition")).root
    screens = {name: read.screen(path) for name, path in SCREENS.items() if f"tags/{path}.gui_screen_widget_definition" in kit.entries}
    pictures = {}
    for path in sorted(read.bitmaps):
        root = read._tag(path, "bitmap")
        if root is not None:
            pictures[path] = sprites(root)
    return {"screens": screens, "moves": read.sets, "pictures": pictures, "colours": {"": _n(shared["text color"]), **colours}, "shadow": _n(shared["shadow color"]),
            "sounds": {k: sounds[k].path for k in sounds.keys() if getattr(sounds[k], "path", "")},
            "words": {k: read.words(p) for k, p in WORDS.items()}}, read.bitmaps
