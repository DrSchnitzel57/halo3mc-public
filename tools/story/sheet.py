"""
Makes two things of part*.txt: the sheet of lines for whoever speaks them (a text to read and a table for
programs), and what the game reads. ``converter/h3ek/recorded.py`` takes what was recorded.

A sound is called after its line's place in its scene, and the sheet is out to be recorded: no line may move any more.
New ones go behind the last line of a scene, or into a scene of their own.

    python tools/story/sheet.py FOLDER
"""
import csv
import json
import re
import subprocess
import sys
from collections import Counter
from pathlib import Path

HERE = Path(__file__).parent
GAME = HERE.parents[1] / "fabric" / "src" / "main" / "resources" / "halo3mc" / "story.json"
SOUNDS = HERE.parents[1] / "fabric" / "src" / "main" / "resources" / "assets" / "halo3mc" / "halo" / "sounds" / "story"
TOP = """LINES FOR THE BLOCKY HALO
{count} lines, {voices} voices

WHAT TO MAKE
  One sound file for every line, named exactly as it says under FILE.
  WAV, one channel (mono), 48 kHz or 44.1 kHz, 16 bit. MP3 is fine if that is all your tool makes.
  Clean voice only: no music, no echo, no radio, no robot effect. The game adds those.
  Not more than a fifth of a second of silence before or after. About the same loudness for all of them.
  Put them all in one folder. If you change a line, tell me which, so the words on the screen match.

WHERE TO BEGIN
  Part 1 and Part 2 with Cortana, Chief, the Monitor and the Commander. That is the story.
  Then Part 3, which is what you hear most while playing. The rest can come later: whatever is missing
  shows as words on the visor until its sound is there.

THE VOICES
  None of them should be a copy of a real actor. Make your own, and keep the same one for all lines of a character.

"""


def parts():
    for path in sorted(HERE.glob("part*.txt")):
        title, sections = "", []
        for line in path.read_text(encoding="utf-8").splitlines():
            if line.startswith("= "):
                title, sections = line[2:], []
                yield title, sections
            elif line.startswith("## "):
                slug, when = line[3:].split(": ", 1)
                sections.append((slug, when, [[]]))
            elif line.strip() == "-":
                sections[-1][2].append([])
            elif line.strip():
                who, mood, how, says = (x.strip() for x in line.split("|", 3))
                sections[-1][2][-1].append((who, mood, "" if how == "-" else how, says))


def main(out: Path, base_ref: str | None = None) -> None:
    known = [tuple(x.strip() for x in l.split("|", 2)) for l in (HERE / "voices.txt").read_text(encoding="utf-8").splitlines() if l.strip()]
    rows, text, game = [], [], {}
    for title, sections in list(parts()):
        text += ["", "=" * 100, title, "=" * 100, ""]
        for slug, when, talks in sections:
            text += ["", f"--- {when} ---", ""]
            for t, talk in enumerate(talks):
                if len(talks) > 1:
                    text += [f"  Version {t + 1}" if title.startswith(("PART 3", "PART 4", "PART 7", "PART 9", "PART 11")) else "  Then" if t else "  First", ""]
                for n, (who, mood, how, says) in enumerate(talk):
                    if who not in {k[0] for k in known}:
                        raise SystemExit(f"nobody is called {who}")
                    file = f"{who}_{slug}_{chr(97 + t)}{n + 1}.wav"
                    rows.append((file, who, says, mood, how, when, title.split(":")[0].split(".")[0].title()))
                    text += [f"  FILE:     {file}", f"  VOICE:    {who}", f"  EMOTION:  {mood}"] + ([f"  HOW:      {how}"] if how else []) + [f"  LINE:     {says}", ""]
            game[slug] = [[{"who": who, "says": says} for who, _, _, says in talk] for talk in talks]
    names = Counter(r[0] for r in rows)
    twice = [n for n, k in names.items() if k > 1]
    if twice:
        raise SystemExit(f"twice: {twice}")
    many = Counter(r[1] for r in rows)
    top = TOP.format(count=len(rows), voices=len(known))
    for key, name, how in known:
        top += f"  {key}   ({name}, {many[key]} lines)\n" + "".join(f"      {l}\n" for l in re.findall(r".{1,96}(?:\s|$)", how)) + "\n"
    out.mkdir(parents=True, exist_ok=True)
    (out / "Voice lines.txt").write_text(top + "\n".join(text) + "\n", encoding="utf-8-sig", newline="\r\n")
    with open(out / "Voice lines table.csv", "w", encoding="utf-8-sig", newline="") as file:
        writer = csv.writer(file)
        writer.writerow(["file", "voice", "line", "emotion", "how to say it", "when it plays", "part"])
        writer.writerows(rows)
    prev_lines: dict[str, str] = {}
    old_data = None
    if base_ref:
        rel = GAME.relative_to(HERE.parents[1]).as_posix()
        raw = subprocess.check_output(["git", "show", f"{base_ref}:{rel}"], cwd=HERE.parents[1])
        old_data = json.loads(raw.decode("utf-8"))
    elif GAME.is_file():
        old_data = json.loads(GAME.read_text(encoding="utf-8"))
    if old_data:
        for slug, talks in old_data.get("scenes", {}).items():
            for t, talk in enumerate(talks):
                for n, line in enumerate(talk):
                    prev_lines[f"{line['who']}_{slug}_{chr(97 + t)}{n + 1}"] = line["says"]
    recorded = {p.stem for p in SOUNDS.glob("*.hks")} if SOUNDS.is_dir() else set()
    batch = []
    new_count = updated_count = 0
    for r in rows:
        stem = Path(r[0]).stem
        if stem not in recorded:
            batch.append(r)
            new_count += 1
        elif prev_lines.get(stem) != r[2]:
            batch.append(r)
            updated_count += 1
    with open(out / "Batch to record.csv", "w", encoding="utf-8-sig", newline="") as file:
        writer = csv.writer(file)
        writer.writerow(["file", "voice", "line", "emotion", "how to say it", "when it plays", "part"])
        writer.writerows(batch)
    batch_text = [
        f"BATCH TO RECORD: {len(batch)} lines ({new_count} new, {updated_count} refreshed; {len(recorded)} existing .hks in sounds/story/)",
        "",
    ]
    last_when = None
    for file_, who, says, mood, how, when, part in batch:
        if when != last_when:
            batch_text += [f"--- {when} ---", ""]
            last_when = when
        batch_text += [f"  FILE:     {file_}", f"  VOICE:    {who}", f"  EMOTION:  {mood}"] + ([f"  HOW:      {how}"] if how else []) + [f"  LINE:     {says}", ""]
    (out / "Batch to record.txt").write_text("\n".join(batch_text) + "\n", encoding="utf-8-sig", newline="\r\n")
    names_ = {key: name.split(",")[0] for key, name, _ in known}
    GAME.parent.mkdir(parents=True, exist_ok=True)
    GAME.write_text(json.dumps({"names": names_, "scenes": game}, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(len(rows), "total lines,", len(batch), "in batch (", new_count, "new,", updated_count, "refreshed),", dict(Counter(r[1] for r in batch)), "by voice")


if __name__ == "__main__":
    args = sys.argv[1:]
    base = None
    if "--base" in args:
        idx = args.index("--base")
        base = args[idx + 1]
        args = args[:idx] + args[idx + 2:]
    main(Path(args[0]), base)
