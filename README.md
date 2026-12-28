# halo3mc

A Fabric mod for Minecraft Java **26.4.1** that rebuilds Halo 3 inside ordinary Minecraft worlds — weapons, shields, movement, enemies, vehicles, Scarabs, 24 multiplayer maps, 9 campaign levels, an original 4-Act Halo 3.5 survival campaign with live in-world cutscenes, and CouchCraft controller / split-screen play — using Halo 3 files you already own.

> **Unofficial fan mod.** Not affiliated with Microsoft, Halo Studios, Bungie, or Mojang. Halo and Halo 3 are trademarks of Microsoft. No Microsoft/Halo assets are distributed here — the local setup tool converts them on your own PC from your Steam copy of Halo 3.

---

## Quick Start for Players (No Coding Required)

Like Project Reclaimer, **halo3mc Setup** automatically finds your Steam Halo 3 files and builds the mod packs for you locally. You do **not** need Prism Launcher, Python, Java JDK, or a terminal.

### What You Need
1. **Minecraft Java Edition 26.4.1** (using the official Minecraft Launcher, Modrinth App, Prism Launcher, or CurseForge — Vulkan is now the default graphics backend).
2. **Fabric Loader 0.20.1+** and **Fabric API** for Minecraft 26.4.1.
3. **Halo: The Master Chief Collection (Halo 3)** and the free **Halo 3 Editing Kit (H3EK)** installed on Steam *(Steam → Library → search "Halo 3 Editing Kit" under Tools)*.

### 3-Step Install
1. **Download the release bundle** (`halo3mc-setup.exe` + `halo3mc.jar`) from the Releases page and put them in the same folder.
2. **Run `halo3mc-setup.exe`:**
   - It automatically detects your Steam **Halo 3 Editing Kit**, your **MCC Halo 3 audio** (with a voice language selector: English, French, German, Italian, Spanish), and any installed **Minecraft `mods/` folder** (Official `.minecraft\mods`, Prism, Modrinth, CurseForge — or choose any export folder such as `Desktop\halo3mc-mods`).
   - Pick which extra multiplayer maps and campaign levels you want (you can re-run anytime to add more later) and click **Convert & Install Selected Packs**.
   - A starter pack finishes in a few minutes; the full library uses parallel CPU workers.
3. **Load with Fabric & Play:**
   - **Official Minecraft Launcher:** Run the [Fabric Installer](https://fabricmc.net/use/installer/) for Minecraft **26.4.1**, drop **Fabric API** + all generated `halo3mc*.jar` files into `%APPDATA%\.minecraft\mods`, and launch the new Fabric 26.4.1 profile.
   - **Prism Launcher / Modrinth App / CurseForge:** Create a Minecraft **26.4.1** Fabric instance, add **Fabric API**, and confirm the `halo3mc*.jar` files are in its `mods/` folder.
   - **Recommended JVM settings:** Allocate **8 GB RAM** and add `-XX:+UseZGC` in your launcher's Java arguments for smooth world generation and big fights.

> **Pack layout:** Setup produces a small code jar (`halo3mc.jar`, ~24 MB) plus reusable asset jars (`halo3mc-core-assets.jar`, optional `halo3mc-maps.jar`, and individual `halo3mc-<level>.jar` packs). When updating the mod later, you only swap `halo3mc.jar` — you never need to re-convert your Halo 3 files.

---

## Features

- **Halo 3.5 Open-World Campaign & Live Cutscenes:** Enabled by default on newly created worlds (both **Survival** and **Creative**) with **`Halo Campaign: ON/OFF`** and **`Cutscenes: ON/OFF`** toggles right on Minecraft's normal **Create New World** screen and in **Halo Settings** (including for existing/imported worlds). Features 4 Acts + an optional Act 5 Side Op, 16 live in-world letterboxed cutscenes using real Halo 3 ships and props, and 553 original voiced dialogue lines.
- **Survival Overworld:** Patrols, dropships, Marines, Scarabs, and Flood encounters appear across newly generated chunks alongside bases, wrecks, and outposts. Holding any non-Halo item behaves like ordinary vanilla Minecraft.
- **Custom Games & Battle Royale:** Launch from **Custom Games** on the Halo 3 main menu or `/halo3 match lobby`. Includes Slayer, CTF, Oddball, King of the Hill, Infection, Firefight, Assault, Territories, Juggernaut, VIP, and Battle Royale across 24 Halo 3 maps or generated Minecraft Wilds — with a **Classic Halo (2 guns)** vs. **Survival hotbar** inventory & HUD rule toggle.
- **Halo 3 Campaign Levels:** Explore, build in, and fight through all 9 Halo 3 campaign levels from *Custom Games → Campaign* or `/halo3 map visit <level>`.
- **Scarab piloting:** Start on the main Focus Cannon with automatic top-turret defense. Switch to the Top Plasma Turret with the scroll wheel or `R` for manual control. Both weapons toggle a **2.2× exterior optic scope** with Halo 3's targeting visor HUD and rangefinder.
- **Shaders on Vulkan (Optional):** Compatible out of the box with **Sodium (`0.9.4+mc26.4`) + Iris (`1.12.5+mc26.4.1`) + Complementary Unbound (`r5.10.1`)** in ordinary Minecraft worlds — Halo PBR models, dynamic shadows/FX, first-person weapons, and the Halo ring composite seamlessly over shader skies while Halo 3 maps automatically suspend shaders in-memory for pure Halo 3 rendering.
- **CouchCraft Controllers & Split-Screen:** Native SDL3 gamepad support (works even when a window is unfocused) and 2-player local split-screen via `tools/splitscreen.ps1`.

---

## Controls

| Key / Gamepad | Action |
|---|---|
| Left / Right Click (`RT` / `LT`) | Fire / Zoom or dual-wield fire |
| `R` / `F` / `G` / `H` (`X` / `RB` / `LB` / `D-Pad Right`) | Reload / Melee / Throw grenade / Switch grenade |
| `C` (`D-Pad Up`) | Grappling hook (on foot) |
| Wheel or `R` (controller `Y` or D-pad Up) | Switch Scarab weapon |
| Left click / right click (controller RT / LT or right stick click) | Fire selected Scarab weapon / toggle scope |
| `X` (`D-Pad Left`) | Flashlight |
| `E` (`X`) | Enter/exit vehicle, swap ground weapon |
| `Space` / `Ctrl` (`A` / `LS`) | Jump / Brake / Boost (Banshee flips & rolls) |
| Hold `V` | Mine and attack like vanilla Minecraft while holding a Halo weapon |
| `M` / `O` / `N` | Waypoints / Halo Settings / Forge (Creative) |

---

## Building from Source (For Developers)

Requirements: **JDK 25**, **Python 3.12+** (`pip install -r requirements.txt`), and Steam H3EK + MCC.

1. **Run the converter GUI from source** (or CLI):
   ```powershell
   python -m installer.setup_gui
   ```
   Or headless CLI:
   ```bash
   python -m converter.h3ek.library --kit path/to/H3EK.7z --voices path/to/english.fsb --workers 8
   ```
2. **Build the mod & split asset jars:**
   ```bash
   cd fabric
   ./gradlew jar localCoreAssetsJar localPacks
   ```
3. **Build the standalone Windows `halo3mc-setup.exe`:**
   ```powershell
   .\installer\build_exe.ps1
   ```
4. **Windows dev helper (`tools/dev.ps1`):** `check`, `test-converter`, `test`, `gametest`, `test-all`, `build`, `build-core-assets`, `install`, `logs`. See [CONTRIBUTING.md](CONTRIBUTING.md) and [docs/HANDOFF.md](docs/HANDOFF.md).

## Repository Layout

| Path | Description |
|---|---|
| `converter/h3ek` | Parallel converter extracting Halo 3 Editing Kit tags & MCC audio locally |
| `installer/` | Standalone Windows Setup GUI, Steam/launcher auto-detection, split-jar packager & PyInstaller script |
| `fabric/src/main` | Fabric mod source code + 553 original survival story voice lines |
| `fabric/src/test` | JUnit unit tests (run with or without converted assets) |
| `fabric/src/gametest` | Live headless-server Fabric GameTests |
| `tools/` | Repo safety guard (`check.py`), Windows dev helper (`dev.ps1`), split-screen launcher (`splitscreen.ps1`), and story scripts |

## License & Credits

The code in this repository is licensed under the MIT License (`LICENSE`). Converted game data stays under Microsoft's rights and is never redistributed here.

Built with [Fabric](https://fabricmc.net), [jolt-jni](https://github.com/stephengold/jolt-jni), [Jolt Physics](https://github.com/jrouwe/JoltPhysics), NumPy, SciPy, and Pillow. The 553 survival campaign voice lines were generated specifically for this mod using VoxCPM2.
