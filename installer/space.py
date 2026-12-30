"""How much room a conversion needs, and how much there is."""
from __future__ import annotations

import ctypes
import os
import shutil
from pathlib import Path

from converter.h3ek import library, maps
from converter.h3ek.archive import open_kit

MB = 1 << 20
#: What the finished packs weigh, in MB. The maps share most of their pictures, so they weigh little each.
CORE, MAPS, MAP = 3100, 2000, 60
LEVELS = {"sierra_117": 800, "crows_nest": 400, "tsavo_highway": 1000, "the_storm": 450, "floodgate": 550,
          "the_ark": 850, "the_covenant": 1150, "cortana": 550, "halo": 1550}


def finished(some_maps: list[str], some_levels: list[str]) -> int:
    """About how many bytes the packs come to."""
    extra = [m for m in some_maps if m not in library.HOME]
    return (CORE + (MAPS + MAP * len(extra) if extra else 0) + sum(LEVELS[n] for n in some_levels)) * MB


def unpacked(kit: Path, work: Path, some_maps: list[str], some_levels: list[str], sfx: bool) -> int:
    """How many bytes still have to be taken out of the kit."""
    opened = open_kit(kit, work / "kit")
    return sum(e.size for e in opened.missing(library.wanted(opened, set(some_maps), set(some_levels), sfx)))


def _drive(folder: Path) -> Path:
    """The nearest folder above that exists already."""
    folder = folder.absolute()
    while not folder.exists() and folder != folder.parent:
        folder = folder.parent
    return folder


def short(kit: Path, work: Path, mods: Path, some_maps: list[str], some_levels: list[str], sfx: bool, keep: bool) -> str | None:
    """What to tell somebody whose disk is too full; None when everything fits."""
    out, packs = unpacked(kit, work, some_maps, some_levels, sfx), finished(some_maps, some_levels)
    done = sum(f.stat().st_size for f in (work / "converted").rglob("*") if f.is_file())
    here, there = _drive(work), _drive(mods)
    need = {here: out + max(0, packs - done), there: packs}
    if here.stat().st_dev == there.stat().st_dev:
        # What was unpacked is thrown away before the packs are written, and what is packed goes piece by piece.
        need = {here: out + max(0, packs - done) + (packs if keep else 0)}
    for drive, bytes_ in need.items():
        free = shutil.disk_usage(drive).free
        if free < bytes_ + 1024 * MB:
            return f"{drive.anchor or drive} needs about {bytes_ / 2 ** 30 + 1:.0f} GB free for this, and has {free / 2 ** 30:.0f} GB."
    return None


def memory() -> int:
    """How many GB of memory this computer has."""
    if os.name != "nt":
        return round(os.sysconf("SC_PAGE_SIZE") * os.sysconf("SC_PHYS_PAGES") / 2 ** 30)

    class Status(ctypes.Structure):
        _fields_ = [("length", ctypes.c_ulong), ("load", ctypes.c_ulong), *((n, ctypes.c_ulonglong) for n in "abcdefg")]

    status = Status(length=ctypes.sizeof(Status))
    ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(status))
    return round(status.a / 2 ** 30)


def hands() -> int:
    """How many can work at once: a map takes up to 2 GB of memory while it is made."""
    return max(1, min(8, os.cpu_count() or 1, memory() // 2))
