"""Gives the official Minecraft Launcher a profile of its own for the mod: Fabric, Fabric API and a folder apart from other worlds.

Does what Fabric's own installer does: the launcher only needs the version's description, and fetches the rest itself.
"""
from __future__ import annotations

import hashlib
import json
import os
import shutil
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Callable

VERSIONS = json.loads(Path(__file__).with_name("versions.json").read_text(encoding="utf-8"))
META = "https://meta.fabricmc.net/v2/versions/loader/{minecraft}/{loader}/profile/json"
MODRINTH = "https://api.modrinth.com/v2/project/fabric-api/version/{fabric_api}"
#: The launcher from minecraft.net keeps the first, the one from the Microsoft Store the second.
PROFILES = ("launcher_profiles.json", "launcher_profiles_microsoft_store.json")
KEY = "halo3mc"


def launcher() -> Path | None:
    """The launcher's folder, if it has been started once."""
    folder = Path(os.environ.get("APPDATA", "")) / ".minecraft"
    return folder if any((folder / name).is_file() for name in PROFILES) else None


def home(minecraft: Path) -> Path:
    """Where the profile keeps its worlds, mods and settings."""
    return minecraft / "halo3mc-game"


def _fetch(url: str) -> bytes:
    asked = urllib.request.Request(url, headers={"User-Agent": "halo3mc-setup (github.com/DrSchnitzel57/halo3mc-public)"})
    with urllib.request.urlopen(asked, timeout=60) as told:
        return told.read()


def add(minecraft: Path, memory: int, say: Callable[[str], None], fetch: Callable[[str], bytes] = _fetch) -> Path:
    """Adds the profile, or brings it up to date; returns its mods folder."""
    ready = json.loads(fetch(META.format(**VERSIONS)))
    folder = minecraft / "versions" / ready["id"]
    folder.mkdir(parents=True, exist_ok=True)
    (folder / f"{ready['id']}.json").write_text(json.dumps(ready, indent=2), encoding="utf-8")
    say(f"Fabric {VERSIONS['loader']} for Minecraft {VERSIONS['minecraft']} is in the launcher")

    mods = home(minecraft) / "mods"
    mods.mkdir(parents=True, exist_ok=True)
    _fabric_api(mods, say, fetch)

    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")
    for name in PROFILES:
        known = minecraft / name
        if not known.is_file():
            continue
        text = json.loads(known.read_text(encoding="utf-8"))
        shutil.copy2(known, known.with_name(f"{name}.before-halo3mc"))
        # What the player changed in it himself stays.
        text.setdefault("profiles", {})[KEY] = {
            "name": "halo3mc", "type": "custom", "icon": "Diamond_Sword", "created": now,
            "javaArgs": f"-Xmx{memory}G -XX:+UseZGC",
            **text["profiles"].get(KEY, {}),
            "gameDir": str(home(minecraft)), "lastVersionId": ready["id"], "lastUsed": now,
        }
        part = known.with_name(f"{name}.part")
        part.write_text(json.dumps(text, indent=2), encoding="utf-8")
        part.replace(known)
    say("The launcher has a profile called halo3mc, with worlds and settings of its own")
    return mods


def _fabric_api(mods: Path, say: Callable[[str], None], fetch: Callable[[str], bytes]) -> None:
    version = json.loads(fetch(MODRINTH.format(fabric_api=urllib.parse.quote(VERSIONS["fabric_api"]))))
    file = next((f for f in version["files"] if f["primary"]), version["files"][0])
    target = mods / f"fabric-api-{VERSIONS['fabric_api']}.jar"
    if not target.exists():
        data = fetch(file["url"])
        if hashlib.sha512(data).hexdigest() != file["hashes"]["sha512"]:
            raise RuntimeError("Fabric API did not arrive whole; please try again")
        for old in mods.glob("fabric-api-*.jar"):
            old.unlink()
        target.write_bytes(data)
    say(f"Fabric API {VERSIONS['fabric_api']} is in its mods folder")


def memory(has: int) -> int:
    """How many GB the game gets on a computer that has so many."""
    return max(3, min(8, has // 2))
