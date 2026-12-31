"""What the finished setup checks about itself on GitHub: ``halo3mc-setup.exe --selftest <report.txt> [picture.png]``.

It has no Halo files there, so this is about everything around them: helpers that start, a stop that stops, packs that arrive.
"""
from __future__ import annotations

import json
import os
import tempfile
import time
import traceback
import zipfile
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from installer import fabric, job, packager


def _square(n: int) -> int:
    return n * n


def _wait(_n: int) -> None:
    time.sleep(60)


def many(_job: job.Job, say, step) -> list[str]:
    """Several helpers at once, like the converter has them."""
    with ProcessPoolExecutor(3) as pool:
        for n, got in enumerate(pool.map(_square, range(12))):
            step("squares", n + 1, 12)
            say(str(got))
    return []


def endless(_job: job.Job, say, step) -> list[str]:
    with ProcessPoolExecutor(3) as pool:
        waits = [pool.submit(_wait, n) for n in range(3)]
        time.sleep(1)
        say(" ".join(map(str, pool._processes)))
        for wait in waits:
            wait.result()
    return []


def _heard(run: job.Run) -> list[tuple]:
    out = []
    while not out or out[-1][0] not in ("done", "failed"):
        out.append(run.told.get(timeout=90))
    run.process.join(30)
    return out


def _alive(pid: int) -> bool:
    if os.name != "nt":
        try:
            os.kill(pid, 0)
            return True
        except OSError:
            return False
    import ctypes
    held = ctypes.windll.kernel32.OpenProcess(0x1000, False, pid)
    if not held:
        return False
    code = ctypes.c_ulong()
    ctypes.windll.kernel32.GetExitCodeProcess(held, ctypes.byref(code))
    ctypes.windll.kernel32.CloseHandle(held)
    return code.value == 259


def helpers(at: Path) -> None:
    told = _heard(job.Run(many, _job(at)))
    assert [int(t[1]) for t in told if t[0] == "say"] == [n * n for n in range(12)], told
    assert told[-1] == ("done", []), told[-1]


def stops(at: Path) -> None:
    run = job.Run(endless, _job(at))
    kind, pids = run.told.get(timeout=90)
    assert kind == "say", (kind, pids)
    run.stop()
    end = time.monotonic() + 15
    while any(_alive(int(p)) for p in pids.split()) and time.monotonic() < end:
        time.sleep(0.2)
    assert not run.process.is_alive() and not any(_alive(int(p)) for p in pids.split()), "somebody goes on working"


def says_why(at: Path) -> None:
    """A folder that is no kit ends in a reason, not in silence."""
    (at / "kit/tags").mkdir(parents=True)
    told = _heard(job.Run(job.convert, _job(at)))
    assert told[-1][0] == "failed" and told[-1][1], told[-1]


def arrives(at: Path) -> None:
    made = at / "work" / job.INSIDE
    for name in ("objects.json", "maps/guardian.ground", "maps/narrows.ground", "maps/halo.ground", "maps/halo/a.look"):
        (made / name).parent.mkdir(parents=True, exist_ok=True)
        (made / name).write_text("{}")
    (made / "packs.json").write_text(json.dumps({"maps": {"maps": ["narrows"], "files": []}, "halo": {"maps": ["halo"], "files": []}}))
    with zipfile.ZipFile(at / "halo3mc.jar", "w") as jar:
        jar.writestr("fabric.mod.json", '{"id": "halo3mc"}')
    told = _heard(job.Run(job.install, _job(at, jar=at / "halo3mc.jar")))
    assert told[-1] == ("done", []), told
    mods = at / "mods"
    assert {f.name for f in mods.iterdir()} == {"halo3mc.jar", "halo3mc-core-assets.jar", "halo3mc-maps.jar", "halo3mc-halo.jar"}, list(mods.iterdir())
    assert packager.installed(mods) == {"guardian", "narrows", "halo"}, packager.installed(mods)
    assert not (at / "work/converted").exists(), "working files are still there"


def profile(at: Path) -> None:
    """The real thing, from Fabric's and Modrinth's own servers."""
    (at / fabric.PROFILES[0]).write_text('{"profiles": {"mine": {"name": "mine"}}}')
    mods = fabric.add(at, 4, lambda _line: None)
    known = json.loads((at / fabric.PROFILES[0]).read_text())["profiles"]
    assert known.keys() == {"mine", fabric.KEY}, known
    version = known[fabric.KEY]["lastVersionId"]
    assert json.loads((at / "versions" / version / f"{version}.json").read_text())["inheritsFrom"] == fabric.VERSIONS["minecraft"]
    with zipfile.ZipFile(next(mods.glob("fabric-api-*.jar"))) as jar:
        assert json.loads(jar.read("fabric.mod.json"))["id"] == "fabric-api"


def window(shot: Path | None) -> None:
    from installer.setup_gui import SetupApp
    app = SetupApp()
    app.geometry("+20+20")
    end = time.monotonic() + 3
    while time.monotonic() < end:
        app.update()
        time.sleep(0.05)
    low = app.winfo_reqheight()
    todo, cut = [app], []
    while todo:
        part = todo.pop()
        todo += part.winfo_children()
        if part.winfo_ismapped() and part.winfo_class() in ("TLabel", "TButton", "TCheckbutton") and part.winfo_width() < part.winfo_reqwidth():
            cut.append(part.cget("text") or part.winfo_class())
    if shot:
        from PIL import ImageGrab
        app.lift()
        app.update()
        x, y = app.winfo_rootx(), app.winfo_rooty()
        ImageGrab.grab((x, y, x + app.winfo_width(), y + app.winfo_height())).save(shot)
    app.destroy()
    assert low <= 700, f"the window wants {low} pixels in height, which is too much for a small laptop"
    assert not cut, f"there is no room for {cut}"


def _job(at: Path, jar: Path | None = None) -> job.Job:
    return job.Job(at / "kit", at / "work", at / "mods", ("guardian",), (), jar=jar, workers=2, build="selftest")


def main(argv: list[str]) -> int:
    report, shot = Path(argv[0]), Path(argv[1]) if len(argv) > 1 else None
    lines, bad = [], 0
    for check in (helpers, stops, says_why, arrives, profile, window):
        started = time.monotonic()
        try:
            with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as at:
                check(shot if check is window else Path(at))
            lines.append(f"ok      {check.__name__}  {time.monotonic() - started:.1f} s")
        except Exception:  # noqa: BLE001 - every check gets its turn
            bad += 1
            lines.append(f"FAILED  {check.__name__}\n{traceback.format_exc()}")
        report.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return 1 if bad else 0
