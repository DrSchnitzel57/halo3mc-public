"""Lines of the blocky ring's story that somebody has recorded, as the game plays them.

    python -m converter.h3ek.recorded <folder with the sound files>

The files are named as ``tools/story/sheet.py`` tells: ``cortana_wake_a2.wav``. WAV, MP3 and whatever else ffmpeg reads will
do. Each loses the silence around it and becomes as loud as Halo's own talk. Vorbis at this one quality has the same
set-up header as the sounds of the kit, so the game needs nothing new to play them. They are the mod's own, and lie with its
code.
"""
from __future__ import annotations

import argparse
import json
import re
import shutil
import struct
import subprocess
import sys
from pathlib import Path

from converter.h3ek.sounds import SETUPS

SCRIPT = Path(__file__).parents[2] / "fabric/src/main/resources/halo3mc/story.json"
#: What the new script needs to know: which of its lines have been spoken, and the step that has the game say them.
STORY = Path(__file__).parents[2] / "tools/story"
KINDS = (".wav", ".mp3", ".ogg", ".flac", ".m4a", ".aac", ".opus")
#: As loud as Halo's mission talk is on average, and what its tags say about playing it.
LOUD, GAIN = -16.0, -3.0
QUALITY, RATE = 1.5, 48000
#: Silence goes, but for a twentieth of a second.
_TRIM = "silenceremove=start_periods=1:start_threshold=-48dB:start_silence=0.05"


def lines() -> dict[str, str]:
    """What every file is called, and what is said in it."""
    out = {}
    for scene, talks in json.loads(SCRIPT.read_text(encoding="utf-8"))["scenes"].items():
        for i, talk in enumerate(talks):
            for k, line in enumerate(talk):
                out[f"{line['who']}_{scene}_{chr(ord('a') + i)}{k + 1}"] = line["says"]
    return out


def _ffmpeg() -> str:
    found = shutil.which("ffmpeg")
    if found:
        return found
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except ImportError:
        return "ffmpeg"


def _run(*more: str) -> subprocess.CompletedProcess:
    return subprocess.run([_ffmpeg(), "-hide_banner", "-nostdin", "-y", *more], capture_output=True, check=True)


def packets(ogg: bytes) -> list[bytes]:
    out, now, at = [], b"", 0
    while at < len(ogg):
        many = ogg[at + 26]
        sizes = ogg[at + 27:at + 27 + many]
        at += 27 + many
        for size in sizes:
            now += ogg[at:at + size]
            at += size
            if size < 255:
                out.append(now)
                now = b""
    return out


def convert(file: Path) -> bytes:
    clean = f"aformat=channel_layouts=mono,aresample={RATE},{_TRIM},areverse,{_TRIM},areverse"
    said = _run("-i", str(file), "-af", clean + ",apad=whole_dur=0.5,ebur128", "-f", "null", "-").stderr.decode("utf-8", "replace")
    loud = float(re.findall(r"I:\s+(-?[\d.]+) LUFS", said)[-1])
    if loud < -60.0:
        raise ValueError("there is nothing to hear in it")
    ogg = _run("-i", str(file), "-af", f"{clean},volume={LOUD - loud:.2f}dB,alimiter=limit=0.89:level=false", "-ac", "1", "-ar", str(RATE),
               "-c:a", "libvorbis", "-q:a", str(QUALITY), "-f", "ogg", "-").stdout
    parts = packets(ogg)
    if parts[2] != SETUPS[1]:
        raise ValueError("this ffmpeg packs Vorbis another way than Halo does")
    samples = struct.unpack_from("<q", ogg, ogg.rindex(b"OggS") + 6)[0]
    noise = b"".join(struct.pack("<H", len(p)) + p for p in parts[3:])
    text = {"class": "mission_dialog", "gain": GAIN, "groups": [{"sounds": [{"at": 0, "size": len(noise), "samples": samples, "ch": 1, "rate": RATE}]}]}
    head = json.dumps(text, separators=(",", ":")).encode()
    return b"HKS1" + struct.pack("<I", len(head)) + head + noise


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", type=Path)
    parser.add_argument("--out", type=Path, default=Path("fabric/src/main/resources/assets/halo3mc/halo"))
    options = parser.parse_args(argv)
    known, done, bad = lines(), {}, 0
    to = options.out / "sounds/story"
    to.mkdir(parents=True, exist_ok=True)
    for file in sorted(f for f in options.folder.rglob("*") if f.suffix.lower() in KINDS):
        name = file.stem.strip().lower().replace(" ", "_")
        if name not in known:
            print(f"! {file.name}: no line is called that")
            bad += 1
            continue
        try:
            data = convert(file)
        except (ValueError, subprocess.CalledProcessError) as e:
            print(f"! {file.name}: {e}")
            bad += 1
            continue
        (to / f"{name}.hks").write_bytes(data)
        seconds = json.loads(data[8:8 + struct.unpack_from("<I", data, 4)[0]])["groups"][0]["sounds"][0]["samples"] / RATE
        done[name] = seconds
        words = len(known[name].split())
        if not words * 0.12 < seconds < words * 1.1 + 2.5:
            print(f"? {file.name}: {seconds:.1f} seconds for {words} words; is it the right one?")
    left = [n for n in known if not (to / f"{n}.hks").exists()]
    print(f"{len(done)} lines taken, {bad} not, {len(left)} of {len(known)} still to come")
    if done and to.resolve().is_relative_to(STORY.parents[1].resolve()):
        anew = STORY / "new/recorded.txt"
        names = done.keys() | set(anew.read_text(encoding="utf-8").split() if anew.is_file() else [])
        anew.write_text("\n".join(sorted(names)) + "\n", encoding="utf-8")
        subprocess.run([sys.executable, str(STORY / "script.py"), "--use"], check=True)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
