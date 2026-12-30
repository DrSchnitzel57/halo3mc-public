"""The work itself, in a process of its own: the window stays alive, and it can be stopped at any moment.

What is told goes through a queue as ``(kind, ...)``: ``say`` a line for the log, ``step`` what is being made and how far it is,
and last either ``done`` with what could not be made, or ``failed`` with the reason.
"""
from __future__ import annotations

import multiprocessing
import os
import shutil
import signal
import subprocess
import traceback
from dataclasses import dataclass
from pathlib import Path

from converter.h3ek import library
from installer import packager

INSIDE = Path("converted/assets/halo3mc/halo")


@dataclass(frozen=True)
class Job:
    kit: Path
    work: Path
    mods: Path
    maps: tuple[str, ...]
    levels: tuple[str, ...]
    voices: Path | None = None
    sfx: Path | None = None
    jar: Path | None = None
    loose: bool = False
    keep: bool = False
    workers: int = 1
    build: str = ""


class Run:
    """One half of a job, ``convert`` or ``install``, while it is going on."""

    def __init__(self, what, job: Job) -> None:
        own = multiprocessing.get_context("spawn")
        self.told = own.Queue()
        self.process = own.Process(target=_begin, args=(what, job, self.told))
        self.process.start()

    def stop(self) -> None:
        """Ends it and everybody it started."""
        if self.process.is_alive():
            if os.name == "nt":
                subprocess.run(["taskkill", "/PID", str(self.process.pid), "/T", "/F"], check=False, stdin=subprocess.DEVNULL,
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=subprocess.CREATE_NO_WINDOW)
            else:
                os.killpg(self.process.pid, signal.SIGKILL)
        self.process.join(10)


def _begin(what, job: Job, told) -> None:
    if os.name != "nt":
        os.setsid()
    try:
        told.put(("done", what(job, lambda line: told.put(("say", line)), lambda *far: told.put(("step", *far)))))
    except Exception as error:  # noqa: BLE001 - whatever it is, the window has to hear of it
        told.put(("say", traceback.format_exc()))
        told.put(("failed", f"{type(error).__name__}: {error}"))


def convert(job: Job, say, step) -> list[str]:
    """Makes everything that was asked for; returns what could not be made. What an earlier run left behind is gone on with."""
    job.work.mkdir(parents=True, exist_ok=True)
    made = job.work / "build.txt"
    if made.exists() and made.read_text(encoding="utf-8") != job.build:
        say("The setup is a newer one, so what the older one made is made again.")
        for old in ("converted", "levels"):
            shutil.rmtree(job.work / old, ignore_errors=True)
    made.write_text(job.build, encoding="utf-8")
    asked = ["--kit", str(job.kit), "--cache", str(job.work / "kit"), "--out", str(job.work / INSIDE),
             "--maps", ",".join(job.maps) or "none", "--levels", ",".join(job.levels) or "none", "--workers", str(job.workers)]
    for name, bank in (("--voices", job.voices), ("--sfx", job.sfx)):
        asked += [name, str(bank)] if bank else []
    failed: list[str] = []

    def heard(line: str) -> None:
        if line.startswith("FAILED "):
            failed.append(line.removeprefix("FAILED "))
        say(line)

    if library.main(asked, heard, step) == 2:
        raise RuntimeError("it stopped half way")
    return failed


def install(job: Job, say, step) -> list[str]:
    """Puts what was made where Minecraft finds it, and clears up behind itself."""
    if not job.keep:
        for used in ("kit", "levels"):
            shutil.rmtree(job.work / used, ignore_errors=True)
    if job.loose:
        packager.install_loose_assets(job.work / INSIDE, job.mods, say, step, move=not job.keep)
    else:
        packager.package_split_jars(job.work / INSIDE, job.mods, say, step, move=not job.keep)
    if job.jar:
        packager.install_main_jar(job.jar, job.mods, say)
    if not job.keep:
        shutil.rmtree(job.work / "converted", ignore_errors=True)
        (job.work / "build.txt").unlink(missing_ok=True)
    return []
