"""What our own scenes borrow from Halo's cutscenes is what the converter takes along."""
import json
from pathlib import Path

import pytest

from converter.h3ek import films

HERE = Path(__file__).resolve().parents[2] / "fabric/src/main/resources/halo3mc"
OURS = sorted((HERE / "films").glob("*.json"))


@pytest.mark.parametrize("path", OURS, ids=lambda p: p.stem)
def test_everything_borrowed_is_taken_along(path):
    for scene in json.loads(path.read_text(encoding="utf-8"))["scenes"]:
        graphs = {c["graph"] for c in scene["cast"].values() if "graph" in c}
        for shot in scene["shots"]:
            graphs |= {d["graph"] for d in shot.get("do", {}).values() if d and "graph" in d}
            if "film" in shot["eye"]:
                assert shot["eye"]["film"].split("/")[0] in {*films.FILMS, *films.BORROWED}
        for graph in graphs:
            if "/cinematics/" in graph and "130lc_epilogue" not in graph:
                assert graph in films.MOVES
        for who in scene["cast"].values():
            if who["id"].startswith("film:objects/characters/marine"):
                assert who["id"][5:].split("@")[0] in {path for path, _, _ in films.ALSO}


def test_every_film_that_is_named_is_there():
    for scene in json.loads((HERE / "cutscenes.json").read_text(encoding="utf-8"))["cutscenes"]:
        name = scene.get("film", "").split(":")[0]
        assert not name or name in films.FILMS or (HERE / "films" / f"{name}.json").exists()
