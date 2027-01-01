"""What lies under the rooms of the wreck: the ways fit together, and the game knows where they are."""
import re
from pathlib import Path

import numpy as np
import pytest

from converter.h3ek import deck, masonry

DECK = Path(__file__).resolve().parents[2] / "fabric/src/main/java/dev/halo3mc/story/Deck.java"


def _java(name):
    found = re.search(rf"\b{name} = new Vec3\(([^)]*)\)", DECK.read_text(encoding="utf-8"))
    return np.array([float(v) for v in found.group(1).split(",")])


@pytest.mark.parametrize("way", [deck.DOWN, deck.UP])
def test_one_length_begins_where_the_last_one_ends(way):
    lengths, end = way.lengths()
    ends = [turn @ np.array([deck.LENGTH, 0, 0]) + at for turn, at in lengths]
    for a, b in zip(ends, [*(at for _, at in lengths[1:]), end]):
        assert np.linalg.norm(a - b) == pytest.approx(0.1, abs=1e-6)
    for turn, _ in lengths:
        assert turn @ turn.T == pytest.approx(np.eye(3), abs=1e-9)
        assert np.degrees(np.arcsin(abs(turn[1, 0]))) < 45  # nobody can walk up anything steeper than 50


def test_down_goes_down_and_up_goes_up():
    assert deck.DOWN.lengths()[1][1] < 57
    assert deck.UP.lengths()[1][1] > 76
    low, high = deck.reaches(np.array([-20.0, 56.0, -51.0]), np.array([20.0, 81.0, 51.0]))
    for way in (deck.DOWN, deck.UP):
        assert (way.lengths()[1] > low).all() and (way.lengths()[1] < high).all()


def test_the_game_knows_where_they_are():
    end = deck.DOWN.lengths()[1]
    assert _java("HALL") == pytest.approx(end + np.array([0, -0.56, 0]), abs=0.02)
    for name, way in (("DOWN", deck.DOWN), ("UP", deck.UP)):
        assert _java(name) == pytest.approx(way.about + way.ahead * way.wall + np.array([0, 1.9, 0]), abs=0.03)
    assert float(re.search(r"TOP = ([\d.]+)", DECK.read_text(encoding="utf-8")).group(1)) < deck.UP.lengths()[1][0]


@pytest.mark.parametrize("gate, way", [("LOW", deck.DOWN), ("HIGH", deck.UP)])
def test_the_doors_stand_in_the_openings(gate, way):
    x, y, z, turn = (float(v) for v in re.search(rf"\b{gate} = new Gate\(new Vec3\(([^)]*)\), ([\d.]+),", DECK.read_text(encoding="utf-8")).expand(r"\1,\2").split(","))
    off = np.array([x, y, z]) - way.about
    assert turn == way.off
    assert way.wall < off @ way.ahead < way.wall + 1.5  # behind the wall of the corridor, in the first length of the way
    assert abs(off @ np.array([way.ahead[2], 0, -way.ahead[0]])) < 0.6 and abs(off[1]) < 0.1


def test_what_is_heard_there_is_what_the_game_asks_for():
    java = DECK.read_text(encoding="utf-8")
    for kind, path in deck.PLAYED:
        assert path in java or kind == "sound", path
    for path in re.findall(r'"((?:sound|levels)/[^"]+)"', java):
        assert any(path == p for _, p in deck.PLAYED), path


class _Row(dict):
    def __getitem__(self, name):
        return dict.__getitem__(self, name)


def test_a_large_tree_of_planes_reads_like_a_small_one():
    leaf = 1 << 31
    large = [_Row({"plane": 5, "back child": 1, "front child": leaf | 7}), _Row({"plane": 65535, "back child": 0xFFFFFFFF, "front child": 3})]
    nodes = masonry.forks(large)
    assert (nodes & 0xFFFF).tolist() == [5, 65535]
    assert (nodes >> 16 & 0xFFFFFF).tolist() == [1, 0xFFFFFF]
    assert (nodes >> 40 & 0xFFFFFF).tolist() == [0x800007, 3]
    small = [_Row({"node data designator": int(n)}) for n in nodes]
    assert masonry.forks(small).tolist() == nodes.tolist()
