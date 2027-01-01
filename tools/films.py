"""Makes the jar with the cutscenes out of your own Halo files, and puts it into the game.

    python tools/films.py [--mods <mods folder>] [--kit <H3EK>] [--out <jar>]

The Editing Kit and the game's voices are looked for where Steam keeps them. It takes a minute or two.
"""
import argparse
import json
import os
import shutil
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path[:0] = [str(ROOT), str(ROOT / "installer")]

META = {"schemaVersion": 1, "id": "halo3mc_films", "version": "0.1.0-alpha", "name": "Halo 3: cutscenes", "depends": {"halo3mc": "*"}}


NEEDS = ROOT / "converter/h3ek/films.txt"


def step(what: str, done: int, whole: int) -> None:
    """One line that says how far it is."""
    print(f"\r{what}: {done} of {whole}   ", end="", flush=True)


def pack(files: Path, jar: Path) -> int:
    """All of a folder as a mod that has nothing but files."""
    jar.parent.mkdir(parents=True, exist_ok=True)
    many = 0
    with zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as out:
        out.writestr("fabric.mod.json", json.dumps(META))
        for path in sorted(files.rglob("*")):
            if path.is_file():
                out.write(path, path.relative_to(files).as_posix())
                many += 1
    return many


def put(jar: Path, mods: Path) -> Path:
    """Into the game, in one go, and only where there is a game."""
    if not (mods / "halo3mc.jar").exists():
        sys.exit(f"There is no halo3mc.jar in {mods}")
    new, to = mods / "halo3mc-films.jar.new", mods / "halo3mc-films.jar"
    shutil.copyfile(jar, new)
    try:
        os.replace(new, to)
    except PermissionError:
        new.unlink()
        sys.exit("Minecraft is still running. Close it and try again.")
    return to


def main() -> int:
    import detect
    from converter.h3ek import archive, library

    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--kit", type=Path, help="H3EK, as a folder or as H3EK.7z")
    parser.add_argument("--cache", type=Path, help="where files taken out of the kit are kept")
    parser.add_argument("--list", action="store_true", help="write down which files of the kit it took, for the next time")
    parser.add_argument("--mods", type=Path, help="the mods folder it is copied into")
    parser.add_argument("--out", type=Path, default=ROOT / "fabric/build/libs/halo3mc-films.jar")
    options = parser.parse_args()
    # The whole of it, and not only what has been taken out of it before.
    there = [lib / "steamapps/common/H3EK" for lib in detect.steam_libraries()]
    kit = options.kit or next((p / "H3EK.7z" for p in there if (p / "H3EK.7z").is_file()), None) or next((p for p in there if (p / "tags").is_dir()), None) or detect.find_h3ek()
    if kit is None:
        sys.exit("The Halo 3 Editing Kit was not found. Say where it is with --kit")
    # Whoever has converted the maps before has most of it unpacked already.
    kept = [ROOT / "data/h3ek/files/files", ROOT / "data/h3ek/files"]
    cache = options.cache or next((p for p in kept if (p / "tags/globals").is_dir()), kept[1])
    opened = archive.open_kit(kit, cache)
    if options.list:
        took, read = set(), opened.read
        opened.read = lambda name: (took.add(name), read(name))[1]
    elif NEEDS.exists():
        # All of it in one go; one after the other would take half an hour.
        opened.take([n for n in NEEDS.read_text(encoding="utf-8").splitlines() if n in opened.entries], hands=min(8, os.cpu_count() or 1), step=step)
    library.open_kit = lambda *_: opened
    fresh = ROOT / "data/films"
    shutil.rmtree(fresh, ignore_errors=True)  # nothing of an older one stays in it
    orders = ["--kit", str(kit), "--cache", str(cache), "--out", str(fresh / "assets/halo3mc/halo"), "--films", "--workers", "1" if options.list else str(min(8, os.cpu_count() or 1))]
    voices = next((v.fsb for v in detect.list_voices(detect.find_mcc_fmod()) if v.code == "english"), None)
    if voices is not None:
        orders += ["--voices", str(voices)]
    print(f"Halo's files: {kit}" + (f"\nVoices: {voices}" if voices else "\nNo voices of the game were found; its own cutscenes stay silent where somebody speaks"))
    done = library.main(orders, step=step)
    print()
    if done:
        return done
    if options.list:
        NEEDS.write_text("\n".join(sorted(took)) + "\n", encoding="utf-8")
        print(f"{NEEDS}: {len(took)} files")
    many = pack(fresh, options.out)
    print(f"{options.out}: {many} files, {options.out.stat().st_size / 1e6:.0f} MB")
    if options.mods:
        print(f"In the game: {put(options.out, options.mods)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
