# halo3mc

A Fabric mod for Minecraft Java 26.3 that brings Halo 3 weapons, shields, movement, enemies, vehicles, Scarab, maps, game modes, audio, and menus into ordinary Minecraft worlds.

> **Unofficial fan mod.** Not affiliated with Microsoft, Halo Studios, Bungie, or Mojang. Halo and Halo 3 are trademarks of Microsoft. No Halo game assets are included in this repository — the converter extracts them locally from your own Halo 3 / H3EK files.

**Alpha status.** The survival overworld, all 24 multiplayer maps, and custom game modes are playable. All 9 campaign levels can be explored, built in, and fought through, though only The Covenant currently has its full scripted story and the other 8 have had limited testing. Heavy fights can drop FPS on older hardware. Keep backups of worlds you care about.

## Requirements

| Component | Requirement |
|---|---|
| Minecraft | Java 26.3 with Fabric Loader 0.19.5+ and Fabric API |
| Java | JDK 25 (for building) |
| Python | 3.12+ with `numpy`, `scipy`, and `Pillow` (`pip install -r requirements.txt`) |
| `H3EK.7z` | Halo 3 Editing Kit (free on Steam for MCC owners) |
| `halo3/fmod/pc/english.fsb` | From your installed Master Chief Collection, for voice lines (optional; without it, only the survival story has voices) |

Converting everything needs ~35 GB of free disk space (the 20 GB in `data/h3ek/files` can be deleted afterward) and ~8 GB of RAM. The converted library is ~14 GB with all campaign levels or ~3 GB with one.

## Setup & Build

1. **Convert your Halo 3 files** (takes hours for all 9 campaign levels; safe to re-run if interrupted, and resumable):

   ```bash
   python -m converter.h3ek.library --kit path/to/H3EK.7z --voices path/to/english.fsb
   ```

   Use `--levels the_covenant,halo` to convert specific levels or `--levels none` to skip campaign levels. Output goes to `fabric/run/resourcepacks/Halo3-Converted` and finishes with `complete`.

2. **Build the jars:**

   ```bash
   cd fabric
   ./gradlew jar localCoreAssetsJar localPacks
   ```

   - `fabric/build/libs/halo3mc.jar`: code only. Replace this file for code updates.
   - `fabric/build/libs/halo3mc-core-assets.jar`: core converted assets and four maps.
   - `fabric/build/libs/halo3mc-maps-*.jar`: the other 20 multiplayer maps.
   - `fabric/build/libs/halo3mc-<level>-*.jar`: individual campaign level jars (for example, `halo3mc-the-covenant-*.jar`).

   Place the code and core jars in `mods` alongside Fabric API and any optional map and campaign jars. Loose files under `halo3mc/assets/` or `resourcepacks/Halo3-Converted/assets/halo3mc/halo/` in the game directory also work. Enabled resource packs take priority.

   On Windows run `.\tools\dev.ps1 build-core-assets` once and copy the core jar into `mods`. With Minecraft closed, run `.\tools\dev.ps1 install` for code updates. Use `-SkipBuild` to reuse a build or `-AllInOne` to bundle code and core assets together. The installer saves rollback copies with a `.jar.disabled` suffix and disables the standalone core jar when switching to the combined build.


3. **Launch Minecraft** (8 GB RAM and `-XX:+UseZGC` recommended to avoid GC stutters during world generation). Dedicated servers use the same jars.

## Controls

| Key | Action |
|---|---|
| Left / Right Click | Fire / Zoom (or fire off-hand weapon) |
| R / F / G / H | Reload / Melee / Throw grenade / Switch grenade type |
| C | Grappling hook |
| X | Flashlight |
| E | Enter/exit vehicle, swap ground weapon |
| Space / Ctrl | Brake / Boost (Banshee: Space + A/D/S for rolls and flips) |
| V (hold) | Mine and attack like vanilla Minecraft while holding a weapon |
| M | Discovered locations / waypoints |
| O | Halo settings (identity, spawns, destruction) |
| N | Forge (Creative mode) |

When holding any non-Halo item, gameplay behaves like vanilla Minecraft.

## Features

- **Survival Overworld:** Patrols, dropships, and Flood spawn naturally alongside camps, crash sites, gun emplacements, and outposts in newly generated chunks. Clearing a site claims it.
- **Multiplayer & Custom Games:** Launch from *Custom Games* or `/halo3 match lobby`. Modes include Slayer, Capture the Flag, Oddball, King of the Hill, Infection, Firefight, Assault, Territories, Juggernaut, VIP, and Battle Royale across all 24 Halo 3 maps, generated Minecraft terrain, or custom player-built maps with bots and/or LAN players (*Matchmaking*).
- **Campaign:** Launch from *Custom Games → Campaign* or `/halo3 map visit the_covenant`. Playable solo or co-op in a destructible block world driven by Halo 3's scripts, squads, dropships, doors, and music. Supports rally points and difficulty selection (`/halo3 map story begin 0|1|2`), free sandbox mode (`/halo3 map story none`), pausing (`/halo3 map story off`), waypoints (`/halo3 map go <place>`), and full resets (`/halo3 map reset`). Enable Minecraft's *Show Subtitles* for dialogue subtitles.
- **Free Roam:** Pause menu → *Halo maps and matches* → *Look around*.
- **Commands:** `/halo3 help`.

## Repository Layout

| Path | Description |
|---|---|
| `converter/h3ek` | Extracts Halo 3 Editing Kit tags and assets into the local library |
| `fabric/src/main` | Fabric mod source code |
| `fabric/src/test` | JUnit unit tests (run with or without converted assets) |
| `fabric/src/gametest` | Fabric GameTests (run against a live headless server) |
| `tools/` | Asset/recipe generators, `check.py` repo guard, and `dev.ps1` Windows helper |
| `CONTRIBUTING.md` | Development conventions and test commands |

## License & Credits

The code in this repository is licensed under the MIT License (`LICENSE`). Converted game data stays under Microsoft's rights and is never redistributed here.

Built with [Fabric](https://fabricmc.net), [jolt-jni](https://github.com/stephengold/jolt-jni), [Jolt Physics](https://github.com/jrouwe/JoltPhysics), NumPy, SciPy, and Pillow. The survival story dialogue was generated specifically for this mod using VoxCPM2.
