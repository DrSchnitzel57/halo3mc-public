"""Packages converted Halo 3 assets into split Fabric pack jars or a loose instance assets folder."""
from __future__ import annotations

import json
import shutil
import uuid
import zipfile
from pathlib import Path
from typing import Callable

ASSET_PREFIX = "assets/halo3mc/halo"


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


def _write_jar(dest: Path, mod_id: str, title: str, converted_halo: Path, rel_files: set[str]) -> Path:
    dest.parent.mkdir(parents=True, exist_ok=True)
    stage = dest.with_name(f".{dest.name}.{uuid.uuid4().hex}.tmp")
    try:
        # ZIP_STORED because .hkm/.h3tx/.hks/.look files are already compressed internally.
        with zipfile.ZipFile(stage, "w", compression=zipfile.ZIP_STORED, allowZip64=True) as zf:
            zf.writestr("fabric.mod.json", _pack_mod_json(mod_id, title))
            for rel in sorted(rel_files):
                src = converted_halo / rel
                if src.is_file():
                    zf.write(src, f"{ASSET_PREFIX}/{rel}")
        stage.replace(dest)
    finally:
        if stage.exists():
            stage.unlink(missing_ok=True)
    return dest


def package_split_jars(converted_halo: Path, mods_dir: Path,
                       log: Callable[[str], None] = lambda _msg: None) -> list[Path]:
    """Write halo3mc-core-assets.jar plus any present maps / campaign level jars into mods_dir."""
    assigned, core = _pack_files(converted_halo)
    written: list[Path] = []
    if core:
        jar = _write_jar(mods_dir / "halo3mc-core-assets.jar", "halo3mc_core_assets",
                         "Halo 3 MC Core Assets", converted_halo, core)
        log(f"Packaged {jar.name} ({len(core)} files)")
        written.append(jar)
    for pack_name in sorted(assigned):
        files = assigned[pack_name]
        if not files:
            continue
        mod_id = f"halo3mc_{pack_name}"
        title = "Halo 3 MC Multiplayer Maps" if pack_name == "maps" else f"Halo 3 MC Level: {pack_name.replace('_', ' ').title()}"
        jar = _write_jar(mods_dir / f"halo3mc-{pack_name}.jar", mod_id, title, converted_halo, files)
        log(f"Packaged {jar.name} ({len(files)} files)")
        written.append(jar)
    return written


def install_loose_assets(converted_halo: Path, mods_dir: Path,
                         log: Callable[[str], None] = lambda _msg: None) -> Path:
    """Copy converted Halo assets into <instance>/halo3mc/assets/halo3mc/halo so mods/ stays clean."""
    instance_dir = mods_dir.parent
    dest = instance_dir / "halo3mc" / "assets" / "halo3mc" / "halo"
    dest.mkdir(parents=True, exist_ok=True)
    copied = 0
    for src in converted_halo.rglob("*"):
        if not src.is_file():
            continue
        rel = src.relative_to(converted_halo)
        out = dest / rel
        if out.is_file() and out.stat().st_size == src.stat().st_size:
            continue
        out.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, out)
        copied += 1
    log(f"Installed loose assets into {dest} ({copied} updated files)")
    return dest


def install_main_jar(source_jar: Path, mods_dir: Path,
                     log: Callable[[str], None] = lambda _msg: None) -> Path:
    """Install halo3mc.jar into mods_dir, safely disabling any previous main jar to .jar.disabled."""
    mods_dir.mkdir(parents=True, exist_ok=True)
    for existing in list(mods_dir.glob("halo3mc*.jar")):
        try:
            with zipfile.ZipFile(existing, "r") as zf:
                if "fabric.mod.json" not in zf.namelist():
                    continue
                mod_id = json.loads(zf.read("fabric.mod.json").decode("utf-8")).get("id")
        except (OSError, zipfile.BadZipFile, ValueError):
            continue
        if mod_id == "halo3mc":
            backup = existing.with_name(f"{existing.name}.{uuid.uuid4().hex[:8]}.jar.disabled")
            existing.rename(backup)
            log(f"Disabled previous main jar -> {backup.name}")
    dest = mods_dir / "halo3mc.jar"
    shutil.copy2(source_jar, dest)
    log(f"Installed {dest.name} ({dest.stat().st_size / 1_048_576:.1f} MB)")
    return dest
