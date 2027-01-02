"""Our own scenes: none of them acts like one of Halo's, and whoever is in them is taken along by the converter."""
import json
import re
from pathlib import Path

import pytest

from converter.h3ek import films

HERE = Path(__file__).resolve().parents[2] / "fabric/src/main/resources/halo3mc"
OURS = sorted((HERE / "films").glob("*.film"))


@pytest.mark.parametrize("path", OURS, ids=lambda p: p.stem)
def test_nobody_does_what_somebody_did_in_halo(path):
    """Only things such as a tube may come from a cutscene: where they stand, and how their lids open."""
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("cast "):
            assert "/cinematics/" not in line.split(" graph ")[-1]
        assert not re.search(r"^\w+ plays .*(cin_(?!cryo)|\d{3}l[a-d]\d)(?!.*cryo)", line)


@pytest.mark.parametrize("path", OURS, ids=lambda p: p.stem)
def test_everybody_is_taken_along(path):
    for who in re.findall(r"^cast \w+ film:(\S+)", path.read_text(encoding="utf-8"), re.M):
        if "/marine" in who:
            assert who.split("@")[0] in {path for path, _, _ in films.ALSO}


def test_every_film_that_is_named_is_there():
    for scene in json.loads((HERE / "cutscenes.json").read_text(encoding="utf-8"))["cutscenes"]:
        name = scene.get("film", "").split(":")[0]
        assert not name or name in films.FILMS or (HERE / "films" / f"{name}.film").exists()


def test_whoever_is_on_a_mission_has_its_scenes_ready():
    """What a chapter plays says whose it is, or nobody would read it ahead and everybody would wait for it."""
    story = HERE.parents[1] / "java/dev/halo3mc/story"
    known = {c["id"]: c.get("mission", "") for c in json.loads((HERE / "cutscenes.json").read_text(encoding="utf-8"))["cutscenes"]}
    for file in story.glob("*.java"):
        text = file.read_text(encoding="utf-8")
        mission = re.search(r'String ID = "(\w+)"', text)
        for film in re.findall(r'plays\("(\w+)"', text) if mission else []:
            assert known[film] == mission[1], film
