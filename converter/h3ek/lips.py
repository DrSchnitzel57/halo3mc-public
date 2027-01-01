"""How a mouth goes with a line.

Halo keeps it beside the sound (``extra info / language permutation info / raw info block / facial animation``): one curve for each of the
shapes a mouth takes (``SHAPES``) and for what the rest of a face does, all over time. The shapes themselves are poses in a graph of the
speaker's own, ``<who>/lipsync/lipsync``: ``facial_animation_overlay`` has ten moods of twenty pictures each from picture 4 on, first the mood
itself, then the shapes from ``Eat`` to ``Cage``, silence, raised eyebrows, another brow, and closed eyes.
"""
from .tagfile import TagFile

#: The engine's own names, in the order of the curves. What follows is the head and the eyes.
SHAPES = ("Silence", "Eat", "Earth", "If", "Ox", "Oat", "Wet", "Size", "Church", "Fave", "Though", "Told", "Bump", "New", "Roar", "Cage",
          "Eyebrow_Raise", "Blink")
#: Everybody who has a face of his own in Halo 3.
FACES = tuple(f"objects/characters/{who}/lipsync/lipsync" for who in
              ("cortana", "marine", "marine/marine_female", "elite", "brute", "miranda", "lord_hood", "truth"))


def curves(kit, path: str) -> list[list[float]]:
    """``[shape, second, how much, second, how much, ...]`` for each shape a line has, or nothing."""
    info = TagFile(kit.read(f"tags/{path}.sound")).root["extra info"]
    if not len(info) or not len(info[0]["language permutation info"]):
        return []
    raw = info[0]["language permutation info"][0]["raw info block"]
    if not len(raw) or not len(raw[0]["facial animation"]):
        return []
    out = []
    for shape, curve in zip(range(len(SHAPES)), raw[0]["facial animation"][0]["facial_animation_curves"]):
        keys = [(round(k["time"], 3), round(k["weight"], 3)) for k in curve["curve keys"]]
        if any(w > 0.01 for _, w in keys):
            out.append([shape, *(v for key in keys for v in key)])
    return out
