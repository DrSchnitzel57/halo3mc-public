"""
How a mouth goes with our own recordings: what Halo's files have for Halo's lines is made here for ours.

    python tools/story/lips.py

It listens to every sound of the story, spells its words out as the shapes a mouth takes (``converter/h3ek/lips.py`` has their names), finds
where in the sound each of them is, and writes ``halo3mc/lips.json``: two characters for every 20th of a second, the shape as a letter from
``a`` on and how much of it there is, 0 to 9. Needs ffmpeg and numpy. To be run again when lines are recorded anew.
"""
import json
import re
import struct
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np

HERE = Path(__file__).parent
ROOT = HERE.parents[1]
sys.path[:0] = [str(HERE), str(ROOT)]

import script  # noqa: E402
from converter.h3ek.lips import SHAPES  # noqa: E402
from converter.h3ek.recorded import SETUPS, _ffmpeg  # noqa: E402

OUT = ROOT / "fabric/src/main/resources/halo3mc/lips.json"
RATE, STEP = 16000, 160
#: Letters a second in the file.
A_SECOND = 20
REST, EAT, EARTH, IF, OX, OAT, WET, SIZE, CHURCH, FAVE, THOUGH, TOLD, BUMP, NEW, ROAR, CAGE = range(16)
OPEN = {EAT, EARTH, IF, OX, OAT, WET}
#: How long each of them takes at most and at least, in hundredths of a second.
SHORTEST = {**{s: 4 for s in range(16)}, **{s: 5 for s in OPEN}, REST: 1}
LONGEST = {**{s: 16 for s in range(16)}, **{s: 34 for s in OPEN}, REST: 400}

#: English to shapes, longest first. Close is enough: nobody reads lips that well, but everybody sees an open mouth on an M.
RULES = [(k, v) for k, v in {
    "tion": (CHURCH, EARTH, NEW), "sion": (CHURCH, EARTH, NEW), "ture": (CHURCH, ROAR), "ough": (OAT,), "augh": (OX,), "eigh": (EAT, IF), "igh": (OX, IF),
    "tch": (CHURCH,), "sch": (SIZE, CAGE), "dge": (CHURCH,), "ear": (EAT, ROAR), "eer": (EAT, ROAR), "air": (EAT, ROAR), "are": (EAT, ROAR), "ire": (OX, ROAR),
    "ore": (OAT, ROAR), "oor": (OAT, ROAR), "our": (OX, WET, ROAR), "oar": (OAT, ROAR), "ure": (WET, ROAR), "ing": (IF, CAGE), "ang": (EAT, CAGE),
    "ong": (OX, CAGE), "ung": (EARTH, CAGE), "sh": (CHURCH,), "ch": (CHURCH,), "th": (THOUGH,), "ph": (FAVE,), "wh": (WET,), "gh": (), "ck": (CAGE,), "ng": (CAGE,),
    "qu": (CAGE, WET), "kn": (NEW,), "wr": (ROAR,), "mb": (BUMP,), "ee": (EAT,), "ea": (EAT,), "ie": (EAT,), "ei": (EAT,), "ey": (EAT,), "ai": (EAT, IF), "ay": (EAT, IF),
    "oa": (OAT,), "oe": (OAT,), "ow": (OX, WET), "ou": (OX, WET), "oo": (WET,), "ue": (WET,), "ew": (WET,), "ui": (WET,), "au": (OX,), "aw": (OX,), "oi": (OAT, IF), "oy": (OAT, IF),
    "ar": (OX, ROAR), "er": (EARTH, ROAR), "ir": (EARTH, ROAR), "ur": (EARTH, ROAR), "or": (OAT, ROAR), "a": (EAT,), "e": (IF,), "i": (IF,), "o": (OX,), "u": (EARTH,), "y": (EAT,),
    "b": (BUMP,), "p": (BUMP,), "m": (BUMP,), "f": (FAVE,), "v": (FAVE,), "s": (SIZE,), "z": (SIZE,), "x": (CAGE, SIZE), "c": (CAGE,), "k": (CAGE,), "g": (CAGE,),
    "j": (CHURCH,), "t": (TOLD,), "d": (TOLD,), "l": (TOLD,), "n": (NEW,), "r": (ROAR,), "w": (WET,), "h": (), "q": (CAGE,)}.items()]
RULES.sort(key=lambda r: -len(r[0]))
#: Words the rules above get wrong and everybody says all the time.
WORDS = {"the": (THOUGH, EARTH), "a": (EARTH,), "i": (OX, IF), "you": (EAT, WET), "your": (EAT, OAT, ROAR), "to": (TOLD, WET), "do": (TOLD, WET), "of": (EARTH, FAVE), "one": (WET, EARTH, NEW),
         "was": (WET, EARTH, SIZE), "what": (WET, EARTH, TOLD), "are": (OX, ROAR), "were": (WET, EARTH, ROAR), "have": (EAT, FAVE), "me": (BUMP, EAT), "we": (WET, EAT), "he": (EAT,),
         "she": (CHURCH, EAT), "be": (BUMP, EAT), "my": (BUMP, OX, IF), "by": (BUMP, OX, IF), "why": (WET, OX, IF), "who": (WET,), "two": (TOLD, WET), "there": (THOUGH, EAT, ROAR),
         "their": (THOUGH, EAT, ROAR), "some": (SIZE, EARTH, BUMP), "come": (CAGE, EARTH, BUMP), "chief": (CHURCH, EAT, FAVE), "marine": (BUMP, EARTH, ROAR, EAT, NEW), "no": (NEW, OAT), "go": (CAGE, OAT),
         "so": (SIZE, OAT), "know": (NEW, OAT), "down": (TOLD, OX, WET, NEW), "now": (NEW, OX, WET), "how": (OX, WET), "ready": (ROAR, IF, TOLD, EAT), "head": (IF, TOLD), "dead": (TOLD, IF, TOLD)}
ALWAYS_LONG = re.compile(r"([aiou])([bcdfgklmnprstvz])e(?=s?$)")
LONG = {"a": (EAT, IF), "i": (OX, IF), "o": (OAT,), "u": (WET,)}


def shapes(says: str) -> list[int]:
    """What a mouth does over these words, with a rest wherever one may be made."""
    out = [REST]
    for word in re.findall(r"[a-z']+|[.,:;!?-]+", says.lower().replace("’", "'")):
        if not word[0].isalpha():
            out.append(REST)
            continue
        word = word.replace("'", "")
        if word in WORDS:
            out += WORDS[word]
        else:
            silent = ALWAYS_LONG.search(word)
            at = 0
            while at < len(word):
                if silent and at == silent.start():
                    out += LONG[word[at]]
                    at += 1
                    continue
                if silent and at == silent.end() - 1 or word[at] == "e" and at == len(word) - 1 and at > 1:
                    at += 1
                    continue
                for letters, mouth in RULES:
                    if word.startswith(letters, at):
                        out += [m for m in mouth if m != out[-1]]
                        at += len(letters)
                        break
                else:
                    at += 1
        out.append(REST)
    return [s for i, s in enumerate(out) if i == 0 or s != out[i - 1]]


def _ogg(data: bytes) -> bytes:
    """A recording as anything else would have it."""
    table = []
    for i in range(256):
        r = i << 24
        for _ in range(8):
            r = (r << 1 ^ 0x04c11db7) & 0xffffffff if r & 0x80000000 else r << 1 & 0xffffffff
        table.append(r)

    def page(packets: list[bytes], samples: int, number: int, flags: int) -> bytes:
        lace = b"".join(b"\xff" * (len(p) // 255) + bytes([len(p) % 255]) for p in packets)
        whole = b"OggS\0" + bytes([flags]) + struct.pack("<qIIIB", samples, 1, number, 0, len(lace)) + lace + b"".join(packets)
        sum_ = 0
        for b in whole:
            sum_ = sum_ << 8 & 0xffffffff ^ table[sum_ >> 24 ^ b]
        return whole[:22] + struct.pack("<I", sum_) + whole[26:]

    head = struct.unpack_from("<I", data, 4)[0]
    sound = json.loads(data[8:8 + head])["groups"][0]["sounds"][0]
    at, packets = 8 + head, []
    while at < len(data):
        many = struct.unpack_from("<H", data, at)[0]
        packets.append(data[at + 2:at + 2 + many])
        at += 2 + many
    out = page([b"\x01vorbis" + struct.pack("<IBIiiiBB", 0, sound["ch"], sound["rate"], 0, 0, 0, 0xb8, 1)], 0, 0, 2)
    out += page([b"\x03vorbis" + bytes(8) + b"\x01", SETUPS[sound["ch"]]], 0, 1, 0)
    for i, p in enumerate(packets):
        last = i == len(packets) - 1
        out += page([p], sound["samples"] if last else min((i + 1) * 1024, sound["samples"]), i + 2, 4 if last else 0)
    return out


def hear(file: Path) -> np.ndarray:
    raw = subprocess.run([_ffmpeg(), "-v", "error", "-i", "-", "-ac", "1", "-ar", str(RATE), "-f", "f32le", "-"], input=_ogg(file.read_bytes()), capture_output=True, check=True).stdout
    return np.frombuffer(raw, np.float32)


def line(file: Path, says: str) -> str:
    x = hear(file)
    many = max(len(x) // STEP, 1)
    parts = np.pad(x, (0, 400))[np.arange(many)[:, None] * STEP + np.arange(400)[None]]
    loud = np.sqrt((parts ** 2).mean(1) + 1e-9)
    loud = np.clip(loud / np.percentile(loud, 92), 0.0, 1.3)
    bands = np.abs(np.fft.rfft(parts * np.hanning(400), 512)) ** 2
    hiss = bands[:, 96:].sum(1) / (bands.sum(1) + 1e-9)
    # How badly each shape goes with each hundredth of a second.
    quiet = np.clip((loud - 0.10) * 9.0, 0.0, 4.0)
    cost = np.empty((16, many))
    for s in range(16):
        cost[s] = np.abs(loud - 0.95) * 1.6 + hiss * 2.0 if s in OPEN else np.abs(loud - 0.45) * 1.2 + 0.25
    cost[SIZE] = cost[CHURCH] = np.clip(0.55 - hiss, 0.0, 1.0) * 2.6 + np.clip(0.12 - loud, 0.0, 1.0) * 6.0
    cost[BUMP] = np.clip(loud - 0.35, 0.0, 1.0) * 2.4 + hiss
    cost[REST] = quiet
    for s in range(1, 16):
        cost[s] += np.clip(0.09 - loud, 0.0, 0.09) * 20.0
    sequence = shapes(says)
    total = np.concatenate([np.zeros((16, 1)), cost.cumsum(1)], 1)
    best, back = np.full((len(sequence) + 1, many + 1), 1e9), np.zeros((len(sequence) + 1, many + 1), int)
    best[0, 0] = 0.0
    for i, s in enumerate(sequence, 1):
        best[i], back[i] = (best[i - 1], np.arange(many + 1)) if s == REST else (best[i], back[i])  # a rest need not be made
        best[i], back[i] = best[i].copy(), back[i].copy()
        for long_ in range(SHORTEST[s], min(LONGEST[s], many) + 1):
            way = best[i - 1, :many + 1 - long_] + total[s, long_:] - total[s, :many + 1 - long_] + (0.25 if s == REST else 0.02 * abs(long_ - (11 if s in OPEN else 7)))
            better = way < best[i, long_:]
            best[i, long_:][better] = way[better]
            back[i, long_:][better] = np.nonzero(better)[0]
    now, at = many, []
    if best[-1, many] >= 1e9:  # far too fast or too slow for the rules: then evenly
        at = [(s, round(i * many / len(sequence)), round((i + 1) * many / len(sequence))) for i, s in enumerate(sequence)]
    else:
        for i in range(len(sequence), 0, -1):
            at.append((sequence[i - 1], back[i, now], now))
            now = back[i, now]
        at.reverse()
    # A letter for what most of its time has, and how much of it: as loud as it is, but no less than half for what shuts the lips.
    what = np.zeros(many, int)
    for s, a, b in at:
        what[a:b] = s
    out = []
    step = 100 // A_SECOND
    for a in range(0, many, step):
        here = np.bincount(what[a:a + step], minlength=16)
        s = int(here.argmax()) if not here[BUMP] >= 2 else BUMP
        much = 0.0 if s == REST else max(0.35 + 0.65 * min(float(loud[a:a + step].mean()), 1.0), 0.8 if s in (BUMP, FAVE) else 0.0)
        out.append(chr(97 + s) + str(min(round(much * 9), 9)))
    return "".join(out)


def main() -> None:
    lines = {file: says for file, (_, says) in script.files(script.read()[1]).items()}
    with ThreadPoolExecutor() as pool:
        done = dict(zip(lines, pool.map(lambda f: line(script.SOUNDS / f"{f}.hks", lines[f]), lines)))
    OUT.write_text("{\n" + ",\n".join(f"{json.dumps(k)}: {json.dumps(v)}" for k, v in sorted(done.items())) + "\n}\n", encoding="utf-8", newline="\n")
    assert len(SHAPES) >= 16
    print(f"{len(done)} lines, {OUT.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
