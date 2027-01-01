"""The voices of the game, put into film files that were made without it."""
import base64
import json
import struct
import zipfile
import zlib

import pytest

from converter.h3ek import sounds
from installer import voices

LINE = "sound/dialog/130_epilogue/letterbox/130lc_010_cor"


def _bank(at, rows):
    """A bank as the game's: rows of name, channels, and its one packet."""
    header, data, names = b"", b"", b""
    lanes = sounds._CHANNELS if isinstance(sounds._CHANNELS, dict) else dict(enumerate(sounds._CHANNELS))
    bits = {v: k for k, v in lanes.items()}
    rate = next(k for k, v in sounds._RATES.items() if v == 48000)
    for name, channels, packet in rows:
        crc = zlib.crc32(sounds.SETUPS[1 if channels > 2 else channels])
        four = channels == 4  # written down as one, with a note behind it
        header += struct.pack("<QII", 1 | rate << 1 | bits[1 if four else channels] << 5 | len(data) // 32 << 7 | 480 << 34, int(four) | 4 << 1 | sounds._SETUP_CHUNK << 25, crc)
        if four:
            header += struct.pack("<II", 4 << 1 | sounds._LAYERS_CHUNK << 25, 4)
        piece = struct.pack("<H", len(packet)) + packet
        data += piece + b"\0" * (64 - len(piece))
        names += (b"\0" * 24 + name.encode()).ljust(sounds._NAME_BYTES, b"\0")
    at.write_bytes(struct.pack("<4s6I", b"FSB5", 1, len(rows), len(header), 0, len(data), sounds._VORBIS) + b"\0" * 32 + header + data)
    at.with_name(at.name + ".info").write_bytes(names)
    return at


@pytest.fixture
def bank(tmp_path):
    return _bank(tmp_path / "english.fsb", [("data\\" + LINE.replace("/", "\\") + ".aif", 1, b"voice"), ("data\\bed.aif", 6, b"all around"), ("data\\wind.aif", 4, b"wind")])


def test_a_bed_from_all_around_is_found(bank):
    with sounds.Bank(bank, bank.with_name(bank.name + ".info")) as b:
        assert b.pieces["bed"].channels == 6
        assert b.pieces["wind"].channels == 4 and b.pieces[LINE].channels == 1
        assert b.packets([b.pieces["bed"]]) == [struct.pack("<H", 10) + b"all around"]


@pytest.fixture
def jar(tmp_path):
    mods = tmp_path / "mods"
    mods.mkdir()
    with zipfile.ZipFile(mods / "halo3mc-films.jar", "w") as z:
        z.writestr("fabric.mod.json", "{}")
        z.writestr(voices.MISSING, json.dumps({LINE: base64.b64encode(b"tag").decode(), "sound/nobody": ""}))
    with zipfile.ZipFile(mods / "halo3mc.jar", "w") as z:
        z.writestr("fabric.mod.json", "{}")
    return mods / "halo3mc-films.jar"


def _convert(tag, path, bank):
    piece = bank.pieces.get(path)
    return (None, ["is not in the bank"]) if piece is None else (tag + b"".join(bank.packets([piece])), [])


def test_what_is_missing_is_put_in(monkeypatch, bank, jar):
    monkeypatch.setattr(sounds, "convert", _convert)
    said = []
    assert voices.main([str(jar.parent), "--voices", str(bank)], said.append) == 0
    with zipfile.ZipFile(jar) as z:
        assert z.testzip() is None and z.read("fabric.mod.json") == b"{}"
        assert z.read(f"assets/halo3mc/halo/sounds/{LINE}.hks") == b"tag" + struct.pack("<H", 5) + b"voice"
        assert list(json.loads(z.read(voices.MISSING))) == ["sound/nobody"]  # the next try may have another bank
    assert not list(jar.parent.glob("*.part"))


def test_without_the_game_the_jar_stays_as_it_was(monkeypatch, jar):
    monkeypatch.setattr(voices.detect, "find_mcc_fmod", lambda: None)
    before = jar.read_bytes()
    assert voices.main([str(jar.parent)], lambda _: None) == 1
    assert jar.read_bytes() == before


def test_a_torn_bank_leaves_the_jar_alone(bank, jar):
    bank.write_bytes(b"FSB5")
    before = jar.read_bytes()
    with pytest.raises(Exception):
        voices.main([str(jar), "--voices", str(bank)], lambda _: None)
    assert jar.read_bytes() == before and not list(jar.parent.glob("*.part"))
