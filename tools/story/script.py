"""
Makes the sheet of the whole new script, for whoever speaks it: a text to read and a table for programs.

It lies in ``new/`` until it has been recorded. Until then the game goes on with ``part*.txt`` and the sounds that belong to it, so
that nobody hears one thing and reads another.

    python tools/story/script.py FOLDER

A scene begins with ``## name [where]: when``. Where is ``campaign``, ``no campaign`` or ``always``. Then come lines, ``who | mood |
how | says``; a ``-`` parts one talk from the next. The mood is one word: more made the voices sound wrong.
"""
import csv
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

HERE = Path(__file__).parent / "new"
WHERE = {"campaign": "Campaign", "no campaign": "Campaign off", "always": "Always"}
SCENE = re.compile(r"## (\w+) \[(campaign|no campaign|always)\]: (.+)")
#: What nobody may speak of in a world without the campaign, or before he has got that far in one.
SECRET = re.compile(r"Gorvane|\bIndex\b|\bIcon\b|\bDawn\b|Hestus|[Cc]itadel|High Charity|[Pp]ortal")
TOP = """THE NEW SCRIPT FOR HALO 3.5
{count} lines, {voices} voices. It replaces every line you recorded before.

WHAT TO MAKE
  One sound file for every line, named exactly as it says under FILE.
  WAV, one channel (mono), 48 kHz or 44.1 kHz, 16 bit. MP3 is fine if that is all your tool makes.
  Clean voice only: no music, no echo, no radio, no robot effect. The game adds those.
  Not more than a fifth of a second of silence before or after. About the same loudness for all of them.
  Put them all in one folder. If you change a line, tell me which, so the words on the screen match.

WHERE TO BEGIN
  Parts 1 to 10 are the campaign, in order. The rest is for the open world.
  You can send them in batches. Whatever is missing shows as words on the visor until its sound is there.

THE CUES
  EMOTION is one word. HOW is only there when it is needed: quiet, slow, fast, shouting, whispered.

THE VOICES
  None of them should be a copy of a real actor. Keep the same voice for all lines of a character.

"""


def read() -> tuple[list[tuple[str, str, str]], list[dict]]:
    voices = [tuple(x.strip() for x in l.split("|", 2)) for l in (HERE / "voices.txt").read_text(encoding="utf-8").splitlines() if l.strip()]
    scenes, part, now = [], "", None
    for path in sorted(HERE.glob("[0-9]_*.txt")):
        for n, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if line.startswith("= "):
                part = line[2:]
            elif line.startswith("#"):
                found = SCENE.fullmatch(line)
                if not found:
                    raise SystemExit(f"{path.name}:{n}: no scene begins like this")
                now = {"name": found[1], "where": found[2], "when": found[3], "part": part, "talks": [[]]}
                scenes.append(now)
            elif line.strip() == "-":
                now["talks"].append([])
            elif line.strip():
                who, mood, how, says = (x.strip() for x in line.split("|", 3))
                now["talks"][-1].append((who, mood, "" if how == "-" else how, says))
    return voices, scenes


def wrong(voices, scenes) -> list[str]:
    out, known = [], {v[0] for v in voices}
    for name, n in Counter(s["name"] for s in scenes).items():
        if n > 1:
            out.append(f"{name} is there {n} times")
    said = defaultdict(list)
    for s in scenes:
        for talk in s["talks"]:
            if not talk:
                out.append(f"{s['name']}: an empty talk")
            for who, mood, how, says in talk:
                said[who, says.lower()].append((s["name"], s["where"]))
                if who not in known:
                    out.append(f"{s['name']}: nobody is called {who}")
                if not re.fullmatch(r"[a-z]+(-[a-z]+)*", mood):
                    out.append(f"{s['name']}: '{mood}' is not one word")
                if how and " " in how and not how.startswith("how to say it: "):
                    out.append(f"{s['name']}: '{how}' is not one word")
                if re.search(r"[’‘“”—–|]|\s\s", says) or not re.search(r"[.!?][\"']?$", says):
                    out.append(f"{s['name']}: {says}")
                if s["where"] != "campaign" and SECRET.search(says):
                    out.append(f"{s['name']} gives something away: {says}")
    for (who, says), where in said.items():
        # The two beginnings never meet in one world.
        if len(set(where)) > 1 and len(says.split()) > 3 and {w for _, w in where} != {"campaign", "no campaign"}:
            out.append(f"{who} says '{says}' in {', '.join(sorted({n for n, _ in where}))}")
    return out


def main(to: Path) -> None:
    voices, scenes = read()
    if found := wrong(voices, scenes):
        raise SystemExit("\n".join(found))
    rows, text, part = [], [], ""
    for s in scenes:
        if s["part"] != part:
            part = s["part"]
            text += ["", "=" * 100, part, "=" * 100, ""]
        text += ["", f"--- {WHERE[s['where']]}: {s['when']} ---", ""]
        for t, talk in enumerate(s["talks"]):
            if len(s["talks"]) > 1:
                text += [f"  Version {t + 1}", ""]
            for n, (who, mood, how, says) in enumerate(talk, 1):
                file = f"{who}_{s['name']}_{chr(97 + t)}{n}.wav"
                rows.append((file, who, says, mood, how, f"{WHERE[s['where']]}: {s['when']}", part.split(".")[0].title()))
                text += [f"  FILE:     {file}", f"  VOICE:    {who}", f"  EMOTION:  {mood}"] + ([f"  HOW:      {how}"] if how else []) + [f"  LINE:     {says}", ""]
    many = Counter(r[1] for r in rows)
    top = TOP.format(count=len(rows), voices=len(voices))
    for key, name, how in voices:
        top += f"  {key}   ({name}, {many[key]} lines)\n" + "".join(f"      {l}\n" for l in re.findall(r".{1,96}(?:\s|$)", how)) + "\n"
    to.mkdir(parents=True, exist_ok=True)
    (to / "New script.txt").write_text(top + "\n".join(text) + "\n", encoding="utf-8-sig", newline="\r\n")
    with open(to / "New script table.csv", "w", encoding="utf-8-sig", newline="") as file:
        writer = csv.writer(file)
        writer.writerow(["file", "voice", "line", "emotion", "how to say it", "when it plays", "part"])
        writer.writerows(rows)
    print(len(rows), "lines in", len(scenes), "scenes;", dict(many))
    print({w: sum(sum(map(len, s["talks"])) for s in scenes if s["where"] == w) for w in WHERE}, sum(len(r[2].split()) for r in rows), "words")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
