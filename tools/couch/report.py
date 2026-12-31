"""Prints what matters of a session: what was checked, what went wrong, and the pictures as text, so that they can be read out of a log."""
import base64
import pathlib
import re
import subprocess
import sys

place = pathlib.Path(sys.argv[1])
logs = [place / name for name in ("play.txt", "server.txt", "one.txt", "two.txt")]
lines = [line for log in logs if log.exists() for line in log.read_text(encoding="utf8", errors="replace").splitlines()]

print("===== CHECKS")
for line in lines:
    if "CHECK " in line or "Script complete" in line or "/dev] Ready" in line or "/dev] FPS" in line or "FRAMES" in line or "[online]" in line or re.search(r"built ahead|logged in with|lost connection|joined the game|left the game|Disconnecting|UUID of player|Connecting to|has another Halo|has no Halo", line):
        print(line)

print("===== TROUBLE")
left = 0
said = set()
for line in lines:
    if re.search(r"ERROR|FATAL|Exception|error:|FAILED|What went wrong|Caused by|Mixin", line) and "CHECK FAIL" not in line:
        left = 12
    if left > 0 and line not in said:
        said.add(line)
        print(line[:400])
    left -= 1
    if len(said) > 400:
        break

print("===== THE END OF IT")
print("\n".join(line[:300] for line in lines[-60:]))

for picture in sorted(place.glob("run/halo/couchcraft-dev/*.png")):
    small = picture.with_suffix(".jpg")
    if sys.platform == "darwin":
        subprocess.run(["sips", "-Z", "960", "-s", "format", "jpeg", "-s", "formatOptions", "62", str(picture), "--out", str(small)], check=True, stdout=subprocess.DEVNULL)
    else:
        subprocess.run(["convert", str(picture), "-resize", "960x", "-quality", "62", str(small)], check=True)
    text = base64.b64encode(small.read_bytes()).decode()
    print(f"===== PICTURE {picture.stem}")
    for i in range(0, len(text), 4000):
        print("PIC " + text[i:i + 4000])
