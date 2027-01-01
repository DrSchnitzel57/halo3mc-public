"""Halo's cutscenes: the camera looks where Halo's does."""
import numpy as np
import pytest

from converter.h3ek import films, space


def _turned(q, v):
    return space.quat_matrix(q) @ np.array(v, float)


@pytest.mark.parametrize("ahead, up", [((1, 0, 0), (0, 0, 1)), ((0, 1, 0), (0, 0, 1)), ((-0.6, 0.0, 0.8), (0.8, 0.0, 0.6)), ((0, 0.6, -0.8), (0.6, 0.64, 0.48))])
def test_the_camera_looks_ahead_and_stands_upright(ahead, up):
    turn = films._look(ahead, up)
    assert _turned(turn, (0, 0, -1)) == pytest.approx(space.vectors(ahead)[0], abs=1e-4)
    assert _turned(turn, (0, 1, 0)) == pytest.approx(space.vectors(up)[0], abs=1e-4)


def test_fades_are_read_out_of_the_scripts():
    assert films.FADE.findall("(fade_out 0 0 0 156)\r\n(fade_in 0 0 0 0)") == [("out", "156"), ("in", "0")]


def test_lines_come_with_their_words():
    written = {"130lc_110_mas": "Two |nwords"}
    assert films._says(written, "sound/dialog/130_epilogue/letterbox/130lc_110_mas") == ["chief", "Two words"]
    assert films._says(written, "sound/dialog/130_epilogue/letterbox/130lc_999_mas") == []
