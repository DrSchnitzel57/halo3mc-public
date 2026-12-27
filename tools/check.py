"""Looks through what is about to be committed for things that must never be public.

    python tools/check.py          what is staged
    python tools/check.py --all    everything that git knows

``private/words.txt`` holds words of your own that must not get out, one in a line; it is never committed itself.
"""
from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).parents[1]
#: Halo's own files, what the converter makes of them, and what is built.
KINDS = re.compile(r"\.(7z|map|iso|xex|fsb|fsb\.info|xma|bik|dds|wav|ogg|mp3|hk\w*|h3\w+|bitmap|scenario\w*|render_model|jar|class|zip|schem|mca)$", re.I)
FOLDERS = re.compile(r"^(data/|private/|docs/|tools/rig/|AGENTS\.md)|(^|/)(resourcepacks|run|build|logs)/")
#: The mod's own that look like them.
OURS = re.compile(r"^fabric/(gradle/wrapper/gradle-wrapper\.jar|src/main/resources/assets/halo3mc/halo/sounds/story/\w+\.hks|src/main/resources/.*\.halomap)$")
LIBRARY = "/assets/halo3mc/halo/"
MOST = 2_000_000


def git(*what: str) -> bytes:
    return subprocess.run(["git", *what], cwd=ROOT, capture_output=True, check=True).stdout


def contents(names: list[str]) -> list[bytes]:
    """What git would commit of each of them."""
    asked = "".join(f":{n}\n" for n in names).encode("utf-8")
    said = subprocess.run(["git", "cat-file", "--batch"], cwd=ROOT, input=asked, capture_output=True, check=True).stdout
    out, at = [], 0
    for _ in names:
        end = said.index(b"\n", at)
        size = int(said[at:end].rsplit(b" ", 1)[1])
        out.append(said[end + 1:end + 1 + size])
        at = end + size + 2
    return out


def faults(name: str, data: bytes, words: list[str]) -> list[str]:
    out = []
    if not OURS.match(name):
        if KINDS.search(name) or LIBRARY in f"/{name}":
            out.append("is a file of Halo's, or a built one")
        if FOLDERS.search(name) and not name.startswith("fabric/src/"):
            out.append("lies in a folder that stays private")
    if len(data) > MOST:
        out.append(f"has {len(data) / 1e6:.0f} MB")
    text = f"{name}\n".encode().lower() + data.lower()
    out += [f"has the word {w!r} in it" for w in words if w.lower().encode() in text]
    return out


def main(argv: list[str]) -> int:
    listed = git("ls-files", "-z") if "--all" in argv else git("diff", "--cached", "--name-only", "--diff-filter=ACMR", "-z")
    own = ROOT / "private/words.txt"
    words = [w.strip() for w in own.read_text(encoding="utf-8").splitlines() if w.strip()] if own.exists() else []
    bad = 0
    names = [n for n in listed.decode("utf-8").split("\0") if n]
    for name, data in zip(names, contents(names)):
        for fault in faults(name, data, words):
            print(f"{name} {fault}")
            bad += 1
    if bad:
        print(f"{bad} things must not be public; nothing was committed" if "--all" not in argv else f"{bad} things must not be public")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
