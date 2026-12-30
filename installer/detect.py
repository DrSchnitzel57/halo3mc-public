"""Auto-detect Steam Halo 3 Editing Kit, MCC voice banks, and Minecraft mods folders."""
from __future__ import annotations

import os
import re
from dataclasses import dataclass
from pathlib import Path

VOICE_LABELS: dict[str, str] = {
    "english": "English",
    "french": "French",
    "german": "German",
    "italian": "Italian",
    "mexican": "Spanish (Latin America)",
    "spanish": "Spanish (Spain)",
}


@dataclass(frozen=True)
class VoiceBank:
    code: str
    label: str
    fsb: Path
    info: Path


def _registered() -> list[Path]:
    """Where Steam says it is."""
    try:
        import winreg
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, r"Software\Valve\Steam") as key:
            return [Path(winreg.QueryValueEx(key, "SteamPath")[0])]
    except (ImportError, OSError):
        return []


def steam_libraries() -> list[Path]:
    """Return all Steam library root folders discovered on this Windows machine."""
    roots: list[Path] = []
    candidates = [
        *_registered(),
        Path("C:/Program Files (x86)/Steam"),
        Path("C:/Program Files/Steam"),
        Path("D:/SteamLibrary"),
        Path("E:/SteamLibrary"),
    ]
    for base in candidates:
        if base.is_dir() and base not in roots:
            roots.append(base)
        vdf = base / "steamapps" / "libraryfolders.vdf"
        if vdf.is_file():
            try:
                text = vdf.read_text(encoding="utf-8", errors="ignore")
                for match in re.findall(r'"path"\s+"([^"]+)"', text):
                    lib = Path(match.replace("\\\\", "\\"))
                    if lib.is_dir() and lib not in roots:
                        roots.append(lib)
            except OSError:
                pass
    return roots


def find_h3ek(extra_paths: list[Path] | None = None) -> Path | None:
    """Locate H3EK.7z or an already-extracted H3EK tags folder."""
    checks: list[Path] = list(extra_paths or [])
    env = os.environ.get("HALO3MC_H3EK")
    if env:
        checks.append(Path(env))
    checks += [Path("data/h3ek/files"), Path("data/h3ek/H3EK.7z")]
    for lib in steam_libraries():
        h3ek = lib / "steamapps" / "common" / "H3EK"
        checks.append(h3ek / "H3EK.7z")
        checks.append(h3ek)
    for path in checks:
        if path.is_file() and path.name.lower().endswith(".7z"):
            return path
        if path.is_dir() and (path / "tags").is_dir():
            return path
    return None


def find_mcc_fmod(extra_paths: list[Path] | None = None) -> Path | None:
    """Locate Halo 3 MCC's fmod/pc folder containing voice .fsb and sfx.fsb banks."""
    checks: list[Path] = list(extra_paths or [])
    for lib in steam_libraries():
        checks.append(lib / "steamapps" / "common" / "Halo The Master Chief Collection" / "halo3" / "fmod" / "pc")
    for path in checks:
        if path.is_dir() and any(path.glob("*.fsb")):
            return path
    return None


def list_voices(fmod_dir: Path | None) -> list[VoiceBank]:
    """List every installed Halo 3 voice bank (.fsb + .fsb.info, excluding sfx.fsb)."""
    if fmod_dir is None or not fmod_dir.is_dir():
        return []
    banks: list[VoiceBank] = []
    for fsb in sorted(fmod_dir.glob("*.fsb")):
        code = fsb.stem.lower()
        if code == "sfx":
            continue
        info = fsb.with_name(fsb.name + ".info")
        if not info.is_file():
            continue
        banks.append(VoiceBank(code=code, label=VOICE_LABELS.get(code, code.title()), fsb=fsb, info=info))
    banks.sort(key=lambda b: (0 if b.code == "english" else 1, b.label))
    return banks


def find_sfx(fmod_dir: Path | None) -> Path | None:
    """Return MCC's sfx.fsb if both sfx.fsb and sfx.fsb.info exist."""
    if fmod_dir is None:
        return None
    sfx = fmod_dir / "sfx.fsb"
    info = fmod_dir / "sfx.fsb.info"
    return sfx if sfx.is_file() and info.is_file() else None


def find_minecraft_mods() -> list[Path]:
    """Discover likely Minecraft / PrismLauncher / Modrinth / CurseForge mods folders."""
    found: list[Path] = []
    appdata = Path(os.environ.get("APPDATA", ""))
    home = Path.home()

    # PrismLauncher instances
    prism = appdata / "PrismLauncher" / "instances"
    if prism.is_dir():
        for inst in sorted(prism.iterdir()):
            for sub in ("minecraft/mods", ".minecraft/mods"):
                cand = inst / sub
                if cand.is_dir():
                    found.append(cand)
                    break

    # Modrinth App profiles
    modrinth = appdata / "ModrinthApp" / "profiles"
    if modrinth.is_dir():
        for prof in sorted(modrinth.iterdir()):
            cand = prof / "mods"
            if cand.is_dir():
                found.append(cand)

    # CurseForge instances
    cf = home / "curseforge" / "minecraft" / "Instances"
    if cf.is_dir():
        for inst in sorted(cf.iterdir()):
            cand = inst / "mods"
            if cand.is_dir():
                found.append(cand)

    # Vanilla .minecraft
    vanilla = appdata / ".minecraft" / "mods"
    if vanilla.is_dir():
        found.append(vanilla)
    elif (appdata / ".minecraft").is_dir():
        found.append(vanilla)

    # Prioritize instances that already have a halo3mc jar.
    found.sort(key=lambda p: (0 if p.is_dir() and any(p.glob("halo3mc*.jar")) else 1, str(p).lower()))
    return found
