# halo3mc

A Fabric mod for Minecraft Java **26.4.1** that rebuilds Halo 3 inside ordinary Minecraft worlds — weapons, shields, movement, enemies, vehicles, Scarabs, 24 multiplayer maps, 9 campaign levels, an original 4-Act Halo 3.5 survival campaign with live in-world cutscenes, and CouchCraft controller / split-screen play — using Halo 3 files you already own.

> **Unofficial fan mod.** Not affiliated with Microsoft, Halo Studios, Bungie, or Mojang. Halo and Halo 3 are trademarks of Microsoft. No Microsoft/Halo assets are distributed here — the local setup tool converts them on your own PC from your Steam copy of Halo 3.

---

## Setup for Players

> **There is no download yet.** The mod is still being made, so for now it has to be [built from source](#building-from-source-for-developers). What follows is how the setup works, and how it will be once there is a release.

The setup finds the Halo 3 files you own on Steam and makes the mod's packs from them on your own computer. No Halo files are downloaded or sent anywhere.

### What You Need
1. **Minecraft Java Edition 26.4.1** (using the official Minecraft Launcher, Modrinth App, Prism Launcher, or CurseForge — Vulkan is now the default graphics backend).
2. **Fabric Loader 0.20.1+** and **Fabric API** for Minecraft 26.4.1.
3. **Halo: The Master Chief Collection (Halo 3)** and the free **Halo 3 Editing Kit (H3EK)** installed on Steam *(Steam → Library → search "Halo 3 Editing Kit" under Tools)*.

### Install
1. **Start `halo3mc-setup.exe`.** It looks for the Editing Kit, Halo 3's sounds and voices (English, French, German, Italian, Spanish) and your Minecraft installations. Anything it cannot find you can point it to.
2. **Choose where to install.**
   - **Minecraft Launcher (recommended):** the setup adds a profile called `halo3mc` with Fabric, Fabric API and enough memory. It has its own folder, so your other worlds, mods and settings stay as they are.
   - **Prism Launcher, Modrinth App or CurseForge:** make a Minecraft **26.4.1** Fabric instance with **Fabric API** first, then pick its `mods` folder. Give it 8 GB of memory and `-XX:+UseZGC`.
3. **Tick the maps and levels you want and press Install.** It tells you what it is doing and how far it is. You can stop at any time; pressing Install again goes on from there. Run it again later to add or remove packs.

It checks for free space before it starts: about 14 GB for the smallest installation while it works (3 GB when finished), and about 32 GB for everything (13 GB when finished).

> **Pack layout:** Setup produces a small code jar (`halo3mc.jar`, ~24 MB) plus reusable asset jars (`halo3mc-core-assets.jar`, optional `halo3mc-maps.jar`, and individual `halo3mc-<level>.jar` packs). When updating the mod later, you only swap `halo3mc.jar` — you never need to re-convert your Halo 3 files.

---

## Playing with Friends

Open your world to the network or run a server; everybody brings the same `halo3mc.jar` and Halo files made from his own copy. How, and what to do when somebody cannot join: [docs/SERVER.md](docs/SERVER.md).

---

## Features

- **Halo 3.5 Open-World Campaign & Live Cutscenes:** Enabled by default on newly created worlds (both **Survival** and **Creative**) with **`Halo Campaign: ON/OFF`** and **`Cutscenes: ON/OFF`** toggles right on Minecraft's normal **Create New World** screen and in **Halo Settings** (including for existing/imported worlds). Features 4 Acts + an optional Act 5 Side Op, 16 live in-world letterboxed cutscenes using real Halo 3 ships and props, and 553 original voiced dialogue lines.
- **Survival Overworld:** Patrols, dropships, Marines, Scarabs, and Flood encounters appear across newly generated chunks alongside bases, wrecks, and outposts. Holding any non-Halo item behaves like ordinary vanilla Minecraft.
- **Custom Games & Battle Royale:** Launch from **Custom Games** on the Halo 3 main menu or `/halo3 match lobby`. Includes Slayer, CTF, Oddball, King of the Hill, Infection, Firefight, Assault, Territories, Juggernaut, VIP, and Battle Royale across 24 Halo 3 maps or generated Minecraft Wilds — with a **Classic Halo (2 guns)** vs. **Survival hotbar** inventory & HUD rule toggle.
- **Halo 3 Campaign Levels:** Explore, build in, and fight through all 9 Halo 3 campaign levels from *Custom Games → Campaign* or `/halo3 map visit <level>`.
- **Scarab piloting:** Start on the main Focus Cannon with automatic top-turret defense. Switch to the Top Plasma Turret with the scroll wheel or `R` for manual control. Both weapons toggle a **2.2× exterior optic scope** with Halo 3's targeting visor HUD and rangefinder.
- **Shaders on Vulkan (Optional):** Compatible out of the box with **Sodium (`0.9.4+mc26.4`) + Iris (`1.12.5+mc26.4.1`) + Complementary Unbound (`r5.10.1`)** in ordinary Minecraft worlds — Halo PBR models, dynamic shadows/FX, first-person weapons, and the Halo ring composite seamlessly over shader skies while Halo 3 maps automatically suspend shaders in-memory for pure Halo 3 rendering.
- **Controllers and split screen:** every menu and every button works with a controller. Split screen for up to four in one window, without a second account, is being built on [Couchcraft](https://github.com/JCruzGhy/Couchcraft) (MIT, by Zortos and Alomare), which has to be installed beside the mod. It has not been played yet.

---

## Controls

| Key | Controller | Action |
|---|---|---|
| Left / right click | `RT` / `LT` | Fire / zoom, second gun; with blocks and tools in hand, break and place |
| `E` | `X` | Get in and out, swap a gun with one on the ground |
| `R` | `X` | Reload; at a Scarab's helm, the other weapon |
| `F` / `G` / `H` | `RB` / `LB` / D-pad right | Melee / grenade / other kind of grenade. With blocks and tools in hand, `RB` and `LB` go along the bar |
| Wheel | `Y` | Other gun or item; at a Scarab's helm, the other weapon |
| `Space` / `Shift` / `Ctrl` | `A` / `B` / left stick pressed | Jump, brake / crouch / sprint, boost |
| | Right stick pressed | Scope |
| `C` / `X` | D-pad up / left | Grappling hook / flashlight |
| Hold `V` | Hold D-pad down | Mine and build like in Minecraft with a gun in hand |
| `E` / `Esc` | View / Menu | Inventory / pause |
| `M` / `O` / `N` | | Waypoints / Halo settings / Forge (creative) |

The grappling hook gets better as you take bases, for everybody in the world: a stronger winch after 1, a longer cable after 3, two throws in a row after 5, and the best of all of it after 8.

A controller works on every screen: the left stick moves the pointer, the D-pad goes from one thing to the next, `A` takes, `B` goes back. In a chest, `X` takes half and `Y` sends a stack across. Every button, the turning speed, help with aiming and rumble can be changed under **Halo Settings → Controller**.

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
| `installer/` | The Windows setup: its window, what it finds by itself, the packs, the launcher's profile, and its self-test |
| `fabric/src/main` | Fabric mod source code + 553 original survival story voice lines |
| `fabric/src/test` | JUnit unit tests (run with or without converted assets) |
| `fabric/src/gametest` | Live headless-server Fabric GameTests |
| `tools/` | Repo safety guard (`check.py`), Windows dev helper (`dev.ps1`), and story scripts |

## License & Credits

The code in this repository is licensed under the MIT License (`LICENSE`). Converted game data stays under Microsoft's rights and is never redistributed here.

Built with [Fabric](https://fabricmc.net), [jolt-jni](https://github.com/stephengold/jolt-jni), [Jolt Physics](https://github.com/jrouwe/JoltPhysics), NumPy, SciPy, and Pillow. The 553 survival campaign voice lines were generated specifically for this mod using VoxCPM2.
