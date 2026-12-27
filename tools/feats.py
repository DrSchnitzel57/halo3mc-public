"""Writes the advancements of the survival world: the way from the first gun to the first Scarab.

    python3 tools/feats.py

Those with ``items`` are Minecraft's own trigger; everything else is given out by ``frontier/Feats.java``.
"""
import json
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "fabric/src/main/resources/data/halo3mc/advancement/war"
COVENANT = ["plasma_pistol", "plasma_rifle", "needler", "carbine", "spiker", "mauler", "brute_shot"]
POWER = ["rocket_launcher", "sniper_rifle", "beam_rifle", "spartan_laser", "energy_sword", "gravity_hammer", "fuel_rod_gun", "missile_pod", "flamethrower", "sentinel_beam", "plasma_cannon"]
#: name -> (after, picture, title, what for, frame, items)
FEATS = {
    "root": (None, "assault_rifle", "Halo", "The war has come to this world", "task", None),
    "contact": ("root", "plasma_pistol", "First Contact", "Take down one of the Covenant", "task", None),
    "borrowed": ("contact", "needler", "Borrowed Arms", "Pick up one of their guns", "task", COVENANT),
    "power": ("borrowed", "rocket_launcher", "Heavy Hitter", "Get hold of a power weapon", "goal", POWER),
    "leader": ("power", "gravity_hammer", "A Name Less", "Kill one of their leaders and take what he had", "challenge", None),
    "horizon": ("root", "flare", "Smoke on the Horizon", "Find a place somebody is fighting over", "task", None),
    "survivors": ("horizon", "regenerator", "Leave Nobody Behind", "Save the survivors of a crash", "task", None),
    "village": ("survivors", "bubble_shield", "Good Neighbor", "Drive the Covenant out of a village", "goal", None),
    "beachhead": ("horizon", "deployable_cover", "Beachhead", "Clear out a place and make it an outpost", "goal", None),
    "call": ("beachhead", "warthog_spawner", "Call It In", "Call for something by radio at an outpost", "task", None),
    "supplies": ("beachhead", "minecraft:iron_ingot", "War Effort", "Hand over materials at an outpost's radio", "task", None),
    "tank": ("call", "scorpion_spawner", "Heavy Armor", "Drive a Scorpion", "goal", None),
    "hold": ("beachhead", "detached_turret", "Hold the Line", "Keep an outpost when the Covenant come for it", "goal", None),
    "three": ("hold", "missile_pod", "Front Line", "Hold three outposts at once", "goal", None),
    "scarab": ("three", "spartan_laser", "Bring It Down", "Destroy a Scarab", "challenge", None),
    "mine": ("three", "fuel_rod_gun", "Finders Keepers", "Clear a Scarab of its crew and take the controls", "challenge", None),
    "round": ("scarab", "sentinel_beam", "Stay Round", "Talk the Monitor out of squaring the universe", "challenge", None),
}


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    for old in OUT.glob("*.json"):
        old.unlink()
    for name, (after, picture, title, what, frame, items) in FEATS.items():
        show = {"icon": {"id": picture if ":" in picture else f"halo3mc:{picture}"}, "title": {"text": title}, "description": {"text": what}, "frame": frame}
        if after is None:
            show |= {"background": "minecraft:gui/advancements/backgrounds/stone", "show_toast": False, "announce_to_chat": False}
        if name == "root":
            done = {"trigger": "minecraft:tick"}
        elif items:
            done = {"trigger": "minecraft:inventory_changed", "conditions": {"items": [{"items": [f"halo3mc:{i}" for i in items]}]}}
        else:
            done = {"trigger": "minecraft:impossible"}
        out = {"display": show, "criteria": {"done": done}}
        if after:
            out = {"parent": f"halo3mc:war/{after}"} | out
        (OUT / f"{name}.json").write_text(json.dumps(out, indent=2) + "\n", encoding="utf-8")
    print(len(FEATS), "written")


if __name__ == "__main__":
    main()
