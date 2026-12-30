"""Packages converted Halo 3 assets into split Fabric pack jars or a loose instance assets folder."""
from __future__ import annotations

import json
import os
import shutil
import uuid
import zipfile
from pathlib import Path
from typing import Callable

ASSET_PREFIX = "assets/halo3mc/halo"
#: Is told what is being done, and how many are done of how many.
Step = Callable[[str, int, int], None]


def _still(_what: str, _done: int, _whole: int) -> None:
    pass


def _pack_mod_json(mod_id: str, title: str, version: str = "1.0.0") -> str:
    return json.dumps({
        "schemaVersion": 1,
        "id": mod_id,
        "version": version,
        "name": title,
        "description": "Locally converted Halo 3 assets built from the player's own Halo 3 files.",
        "environment": "*",
        "depends": {"halo3mc": "*"},
    }, indent=2) + "\n"


def _pack_files(converted_halo: Path) -> tuple[dict[str, set[str]], set[str]]:
    """Classify every converted file into per-pack sets based on packs.json (empty key '' = core pack)."""
    packs_file = converted_halo / "packs.json"
    packs_meta: dict[str, dict[str, list[str]]] = json.loads(packs_file.read_text(encoding="utf-8")) if packs_file.is_file() else {}
    assigned: dict[str, set[str]] = {}
    taken: set[str] = set()

    for pack_name, row in packs_meta.items():
        bucket: set[str] = set()
        for map_name in row.get("maps", ()):
            for ext in ("look", "ground", "light", "green", "mirror", "json"):
                rel = f"maps/{map_name}.{ext}"
                if (converted_halo / rel).is_file():
                    bucket.add(rel)
            map_dir = converted_halo / "maps" / map_name
            if map_dir.is_dir():
                for child in map_dir.rglob("*"):
                    if child.is_file():
                        bucket.add(child.relative_to(converted_halo).as_posix())
        for rel in row.get("files", ()):
            if (converted_halo / rel).is_file():
                bucket.add(rel)
        assigned[pack_name] = bucket
        taken |= bucket

    core: set[str] = set()
    for child in converted_halo.rglob("*"):
        if not child.is_file():
            continue
        rel = child.relative_to(converted_halo).as_posix()
        if rel not in taken:
            core.add(rel)
    return assigned, core


def _mod_id(jar: Path) -> str | None:
    """What the mod in a jar calls itself."""
    try:
        with zipfile.ZipFile(jar) as zf:
            return json.loads(zf.read("fabric.mod.json").decode("utf-8")).get("id")
    except (OSError, zipfile.BadZipFile, KeyError, ValueError):
        return None


def installed(mods_dir: Path) -> set[str]:
    """The maps and levels whose jars are in a mods folder already."""
    out: set[str] = set()
    for jar in mods_dir.glob("halo3mc*.jar"):
        try:
            with zipfile.ZipFile(jar) as zf:
                out |= {n.rsplit("/", 1)[1].removesuffix(".ground") for n in zf.namelist()
                        if n.startswith(f"{ASSET_PREFIX}/maps/") and n.endswith(".ground")}
        except (OSError, zipfile.BadZipFile):
            continue
    return out


def busy(mods_dir: Path) -> bool:
    """Whether Minecraft holds on to the jars: Windows lets nobody replace them while it runs."""
    for jar in mods_dir.glob("halo3mc*.jar"):
        try:
            os.rename(jar, jar)
        except OSError:
            return True
    return False


def _switch_off(jar: Path, log: Callable[[str], None]) -> None:
    """Fabric leaves it alone under this name; whoever wants it back takes the end off again."""
    gone = jar.with_name(f"{jar.name}.{uuid.uuid4().hex[:8]}.disabled")
    jar.rename(gone)
    log(f"Switched off {jar.name} (now {gone.name})")


def _write_jar(dest: Path, mod_id: str, title: str, converted_halo: Path, rel_files: set[str],
               step: Step = _still, move: bool = False) -> Path:
    dest.parent.mkdir(parents=True, exist_ok=True)
    stage = dest.with_name(f".{dest.name}.{uuid.uuid4().hex}.tmp")
    try:
        # ZIP_STORED because .hkm/.h3tx/.hks/.look files are already compressed internally.
        with zipfile.ZipFile(stage, "w", compression=zipfile.ZIP_STORED, allowZip64=True) as zf:
            zf.writestr("fabric.mod.json", _pack_mod_json(mod_id, title))
            for n, rel in enumerate(sorted(rel_files)):
                if n % 50 == 0:
                    step(f"Packing {dest.name}", n, len(rel_files))
                src = converted_halo / rel
                if src.is_file():
                    zf.write(src, f"{ASSET_PREFIX}/{rel}")
        stage.replace(dest)
    finally:
        stage.unlink(missing_ok=True)
    if move:
        for rel in rel_files:
            (converted_halo / rel).unlink(missing_ok=True)
    return dest


def package_split_jars(converted_halo: Path, mods_dir: Path, log: Callable[[str], None] = lambda _msg: None,
                       step: Step = _still, move: bool = False) -> list[Path]:
    """Writes the core jar and one for each map pack and level into the mods folder.

    Packs that were not made this time are switched off: pictures that several share lie in the core jar, and which those are
    depends on what was made together, so an old pack beside a new core would lack some.
    """
    assigned, core = _pack_files(converted_halo)
    written: list[Path] = []
    if core:
        jar = _write_jar(mods_dir / "halo3mc-core-assets.jar", "halo3mc_core_assets",
                         "Halo 3 MC Core Assets", converted_halo, core, step, move)
        log(f"Packaged {jar.name} ({len(core)} files)")
        written.append(jar)
    for pack_name in sorted(assigned):
        files = assigned[pack_name]
        if not files:
            continue
        mod_id = f"halo3mc_{pack_name}"
        title = "Halo 3 MC Multiplayer Maps" if pack_name == "maps" else f"Halo 3 MC Level: {pack_name.replace('_', ' ').title()}"
        jar = _write_jar(mods_dir / f"halo3mc-{pack_name}.jar", mod_id, title, converted_halo, files, step, move)
        log(f"Packaged {jar.name} ({len(files)} files)")
        written.append(jar)
    for jar in sorted(mods_dir.glob("halo3mc*.jar")):
        if jar not in written and (_mod_id(jar) or "").startswith("halo3mc_"):
            _switch_off(jar, log)
    return written


def install_loose_assets(converted_halo: Path, mods_dir: Path, log: Callable[[str], None] = lambda _msg: None,
                         step: Step = _still, move: bool = False) -> Path:
    """Copy converted Halo assets into <instance>/halo3mc/assets/halo3mc/halo so mods/ stays clean."""
    instance_dir = mods_dir.parent
    dest = instance_dir / "halo3mc" / "assets" / "halo3mc" / "halo"
    dest.mkdir(parents=True, exist_ok=True)
    found = [f for f in converted_halo.rglob("*") if f.is_file()]
    for n, src in enumerate(found):
        if n % 50 == 0:
            step("Copying into the game's folder", n, len(found))
        out = dest / src.relative_to(converted_halo)
        out.parent.mkdir(parents=True, exist_ok=True)
        (shutil.move if move else shutil.copy2)(src, out)
    for jar in sorted(mods_dir.glob("halo3mc*.jar")):
        if (_mod_id(jar) or "").startswith("halo3mc_"):
            _switch_off(jar, log)
    log(f"Installed loose assets into {dest} ({len(found)} files)")
    return dest


def install_main_jar(source_jar: Path, mods_dir: Path,
                     log: Callable[[str], None] = lambda _msg: None) -> Path:
    """Puts halo3mc.jar into the mods folder and switches off the one that was there."""
    mods_dir.mkdir(parents=True, exist_ok=True)
    dest = mods_dir / "halo3mc.jar"
    if source_jar.resolve() == dest.resolve():
        return dest
    fresh = dest.with_name("halo3mc.jar.part")
    shutil.copy2(source_jar, fresh)
    for jar in sorted(mods_dir.glob("halo3mc*.jar")):
        if _mod_id(jar) == "halo3mc":
            _switch_off(jar, log)
    fresh.replace(dest)
    log(f"Installed {dest.name} ({dest.stat().st_size / 1_048_576:.1f} MB)")
    return dest
