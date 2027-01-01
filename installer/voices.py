"""Gives the cutscenes their voices: ``python -m installer.voices <mods folder or jar>``.

The Editing Kit has no voices, only the game has. Film files that were made on a computer without the game say in
``films/voices.json`` what is missing, with the tags that say how each line sounds. Where the game is, this makes those lines
from its own bank of voices and puts them into the jar. The game's files are only read.
"""
from __future__ import annotations

import argparse
import base64
import json
import os
import shutil
import sys
import zipfile
from pathlib import Path

from converter.h3ek import sounds
from installer import detect

MISSING = "assets/halo3mc/halo/" + sounds.UNSAID


def silent(place: Path) -> list[Path]:
    """The jars in which somebody moves his lips and nothing is heard."""
    jars = [place] if place.is_file() else sorted(place.glob("halo3mc*.jar"))
    out = []
    for jar in jars:
        with zipfile.ZipFile(jar) as z:
            if MISSING in z.namelist():
                out.append(jar)
    return out


def speak(jar: Path, fsb: Path) -> list[str]:
    """Puts into the jar what is missing. Afterwards it is either whole or as it was. Returns what the bank lacks."""
    part = jar.with_name(jar.name + ".part")
    problems, still = [], {}
    try:
        with zipfile.ZipFile(jar) as old, zipfile.ZipFile(part, "w") as new, sounds.Bank(fsb, fsb.with_name(fsb.name + ".info")) as bank:
            for path, tag in json.loads(old.read(MISSING)).items():
                data, wrong = sounds.convert(base64.b64decode(tag), path, bank)
                problems += [f"{path}: {w}" for w in wrong]
                if data is None:
                    still[path] = tag
                else:
                    new.writestr(f"assets/halo3mc/halo/sounds/{sounds.kept(path)}.hks", data)
            if still:
                new.writestr(MISSING, json.dumps(still))
            for entry in old.infolist():
                if entry.filename != MISSING:
                    with old.open(entry) as a, new.open(entry, "w") as b:
                        shutil.copyfileobj(a, b, 1 << 20)
        os.replace(part, jar)
    finally:
        part.unlink(missing_ok=True)
    return problems


def main(argv: list[str] | None = None, say=print) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("place", type=Path, help="the mods folder, or one jar")
    parser.add_argument("--voices", type=Path, help="the game's own halo3/fmod/pc/<language>.fsb; found by itself where Steam has it")
    options = parser.parse_args(argv)
    jars = silent(options.place)
    if not jars:
        return 0
    found = options.voices or next((v.fsb for v in detect.list_voices(detect.find_mcc_fmod())), None)
    if found is None or not found.is_file():
        say("The cutscenes stay without Halo 3's voices: the Master Chief Collection with Halo 3 was not found. --voices says where its english.fsb is.")
        return 1
    for jar in jars:
        problems = speak(jar, found)
        for p in problems:
            say(f"! {p}")
        say(f"{jar.name}: the cutscenes have their voices now" if not problems else f"{jar.name}: some lines are still missing")
    return 0


if __name__ == "__main__":
    sys.exit(main())
