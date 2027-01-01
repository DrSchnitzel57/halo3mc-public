"""The script of the story: every line can be recorded, belongs to one moment, and the game says all of it."""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parents[2] / "tools" / "story"))
import script


def test_every_line_can_be_recorded():
    voices, scenes = script.read()
    assert script.wrong(voices, scenes) == []


def test_the_open_world_says_all_of_it():
    assert script.unheard(script.read()[1]) == []


def test_every_line_has_its_sound_and_every_sound_its_line():
    """New lines are words only until they have been spoken, but only those that are on the list for it."""
    waiting = {l.strip() for l in (Path(script.__file__).parent / "to_record.txt").read_text(encoding="utf-8").splitlines() if l.strip() and not l.startswith("#")}
    spoken = {p.stem for p in script.SOUNDS.glob("*.hks")}
    assert not waiting & spoken
    assert waiting | spoken == script.files(script.read()[1]).keys()


def test_the_old_campaign_has_all_it_asks_for():
    told = script.old_campaign(script.files(script.read()[1]))
    asked = {"control", "end"}
    for name, whole in (("campaign.json", "milestones"), ("cutscenes.json", "cutscenes")):
        asked |= {one.get("scene", "") for one in json.loads((script.GAME.parent / name).read_text(encoding="utf-8"))[whole]}
    assert asked - {""} == told.keys()


def test_the_game_has_what_the_script_says(tmp_path, monkeypatch):
    now = script.GAME.read_text(encoding="utf-8")
    made = tmp_path / "story.json"
    monkeypatch.setattr(script, "GAME", made)
    script.use()
    assert made.read_text(encoding="utf-8") == now, "run: python tools/story/script.py --use"
