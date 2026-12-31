"""The script of the story: every line can be recorded, belongs to one moment, and the game says all of it."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parents[2] / "tools" / "story"))
import script


def test_every_line_can_be_recorded():
    voices, scenes = script.read()
    assert script.wrong(voices, scenes) == []


def test_the_open_world_says_all_of_it():
    assert script.unheard(script.read()[1]) == []


def test_the_game_has_what_the_script_says(tmp_path, monkeypatch):
    now = script.GAME.read_text(encoding="utf-8")
    made = tmp_path / "halo3mc" / "story.json"
    made.parent.mkdir()
    for name in ("campaign.json", "cutscenes.json"):
        (made.parent / name).write_text((script.GAME.parent / name).read_text(encoding="utf-8"), encoding="utf-8")
    monkeypatch.setattr(script, "GAME", made)
    script.use()
    assert made.read_text(encoding="utf-8") == now, "run: python tools/story/script.py --use"
