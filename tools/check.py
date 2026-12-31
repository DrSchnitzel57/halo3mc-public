"""Checks staged or tracked files for Halo assets, build artifacts, large files, and private strings.

    python tools/check.py          check staged files
    python tools/check.py --all    check all tracked files

Optional gitignored ``private/words.txt`` lists local strings to block (one per line).
"""
from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).parents[1]
#: Halo's own files, what the converter makes of them, and what is built.
KINDS = re.compile(r"\.(7z|map|iso|xex|fsb|fsb\.info|xma|bik|dds|wav|ogg|mp3|hk\w*|h3\w+|bitmap|scenario\w*|render_model|jar|class|zip|schem|mca)$", re.I)
FOLDERS = re.compile(r"^(data/|private/|tools/rig/)|(^|/)(resourcepacks|run|build|logs)/")
#: The mod's own that look like them.
OURS = re.compile(r"^fabric/(gradle/wrapper/gradle-wrapper\.jar|src/main/resources/assets/halo3mc/halo/sounds/story/\w+\.hks|src/main/resources/.*\.halomap)$")
LIBRARY = "/assets/halo3mc/halo/"
MOST = 2_000_000
#: Fabric tells of these on the thread of the network, in the middle of a tick. It crashed a server once.
HASTY = re.compile(rb"\b(Server|Client)PlayConnectionEvents\s*\.\s*DISCONNECT\b")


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
            out.append("matches a blocked Halo asset or build artifact")
        if FOLDERS.search(name) and not name.startswith("fabric/src/"):
            out.append("is in an ignored local/private path")
    if len(data) > MOST:
        out.append(f"exceeds size limit ({len(data) / 1e6:.1f} MB)")
    if name.startswith("fabric/src/main/") and not name.endswith("client/Farewell.java") and HASTY.search(data):
        out.append("hears of a disconnect on the wrong thread: use ServerPlayerEvents.LEAVE, or client/Farewell")
    text = f"{name}\n".encode().lower() + data.lower()
    out += [f"contains blocked private string {w!r}" for w in words if w.lower().encode() in text]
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
        print(f"{bad} blocked issue(s) found; commit aborted" if "--all" not in argv else f"{bad} blocked issue(s) found")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
