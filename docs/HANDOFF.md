# Where things stand

The active Prism build uses **`halo3mc.jar` plus `halo3mc-core-assets.jar`**, the multiplayer map pack and nine level packs. The latest local playtest applies the eight engine classes from `3f5c470` to the previous installed jar. Its bundled story resource therefore differs from a fresh build of main. The installer saved the previous code jar as a disabled rollback.

See [PLAN.md](PLAN.md) for the full 5-milestone roadmap (dev loop & split jars → perf/visual/AI/Scarab polish → fast converter & Setup `.exe` → Halo 3.5 open-world Survival Campaign & live cutscenes → Vulkan/26.4, CouchCraft, & Overworld shaders/DH).

## Local Setup (Windows, i9-9900, TITAN X Pascal, 4K + 1080p)

| What | Where |
|---|---|
| Repository (single repo for code and docs) | `<repo>` |
| Minecraft instance (`mods`, `saves`, `logs`) | `<instance>` (configured in gitignored `private/local.json`) |
| Steam Halo 3 / H3EK (read-only) | `<steam>/Halo The Master Chief Collection/halo3` and `<steam>/H3EK` |
| Java 25 | `<jdk-25>` (configured in gitignored `private/local.json`) |
| Pre-extracted H3EK cache (gitignored) | `data/h3ek/files` (10.97 GB) |
| Converted asset library (unpacked from active jars) | `fabric/run/resourcepacks/Halo3-Converted` (26,805 files, 13.02 GB, gitignored) |
| Local workflow config & blocklist (gitignored) | `private/local.json`, `private/words.txt` |

## Engine handoff through `3f5c470`

- **Rendering and profiling** (`cd756ea`, `95368e3`). Reused map material buffers, grouped map and vegetation draws, reduced repeated sorting and switched physics lookups to loaded chunks. Frame logging reads the renderer name through Minecraft and gates OpenGL timers on the active backend. Prism launched on Vulkan after the crash fix. See the benchmark and logging instructions below.
- **Fog and walking** (`83815c9`, `3f5c470`). Guardian's gray strip persisted with the mist pass disabled and disappeared when the sky layer was hidden. The renderer skips the overlapping fog plane on maps with atmospheric mist. Checked Guardian in OpenGL and Vulkan. The sky now consumes the terrain projection after Minecraft applies walking and hurt motion. View Bobbing follows the player's setting across maps and held items. Vulkan walking captures covered Guardian and Valhalla. Recheck at the reported wall and across a full stride on an open horizon.
- **Hitches** (`3f5c470`). Removed repeated thread priority changes. The background worker cap applies to clients and respects an existing JVM override. Terrain searches reject poor candidates earlier, reuse height samples and release the cached generator after successful placement. The three-seed placement test found 235 sites in 432 regions at 23.9 ms per candidate. The 100,000-input comparison matched the previous slope calculation. These measurements cover terrain search only.
- **Verification.** Latest unit run had 254 passes and one platform skip. The targeted site GameTest passed. An earlier fresh-world run passed 159/160 required GameTests. The patrol cleanup test passed in isolation. Run the full suite again before calling it green.
- **Local playtest.** The owner reported better rendering and performance. Three ten-second Prism gameplay samples averaged 70, 67 and 74 FPS. The longest frame across those samples took 28.9 ms. Recurring frame drops still need a moving, repeatable test.

## Historical baseline before the split-jar rollout (Dec 28, 2026)

- Native Windows Gradle + Java 25 + `.venv` (`numpy`, `scipy`, `Pillow`) verified:
  - Converter tests: 22/22 passed.
  - Unit tests (`gradlew test`): 255 total, 0 failed, 1 skipped (Linux-only `/proc/self/status` memory check in `HullMoverTest`).
  - GameTests (`gradlew runGameTest`): 160/160 required tests passed.
- Fixed `ServerSafetyTest.java` to load `halo3mc.mixins.json` from the classpath instead of assuming classes and resources share one directory (CI now runs `gradlew test` on both Ubuntu and Windows).
- Gated `VehicleSimTest.java` on `Library.open()` (matching `HaloHullTest`) so CI passes cleanly without Halo assets.
- Added `tools/dev.ps1` + local `private/local.json` for checks, tests, `runClient`, jar builds, safe installs, and log summaries.
- Switched to a single-repo setup (`halo3mc-public` tracks `AGENTS.md` and `docs/`; only `private/` stays local).
- Completed full codebase audit and committed the agreed 5-milestone roadmap in `docs/PLAN.md`.
- Removed old disabled `remaster17`, `remaster18`, and `remaster19` jars from `mods/` (kept `remaster20.jar.disabled` as rollback beside the then-active `remaster21.jar`, `maps`, and all 9 campaign level jars).

## Converting / Rebuilding Jars

- No need to re-run the converter unless `converter/` changes — the full unpacked library is in `fabric/run/resourcepacks/Halo3-Converted` (with `packs.json` and `objects.json`).
- Build & install a new main jar (only while Minecraft is closed):
  - `.\tools\dev.ps1 build-core-assets` (copy the core jar into `mods` once), then `.\tools\dev.ps1 build`
  - `.\tools\dev.ps1 install` (verifies game is closed, checks zip entry count, renames old main jar to `.jar.disabled`, copies new jar to `mods/`).
- Map and campaign pack jars only need rebuilding when their own converted files change.

## Repeating the GPU benchmark

With the game closed, run `.\tools\dev.ps1 rigClient`. This creates a fresh flat world in `fabric/run/rig`, visits Floodgate and Guardian at 1280×720, takes spawn screenshots into `shots/` and exits. Read `[rig]` in `logs/latest.log` in that same directory for FPS and p50/p95/p99/worst frame intervals over thirty seconds per map. Compare matching resolutions, camera positions and display settings. The measurements cover map spawn views, with no scripted battle.

From `fabric`, `.\gradlew.bat rigClient -PrigMaps "-Drig.shots=C:\path\to\shots"` redirects captures. Omitting `-PrigMaps` selects the optional local interactive driver if installed.

## Camera preview

In a local Creative world, stand on foot in first person, face a landmark, and run `/halo3c preview`. The camera sweeps up and across the sightline for nine seconds, then returns. Hold Space or Esc for 0.6 seconds to skip. This is a silent scouting tool for reviewing locations before authoring campaign shots.

## Reading Performance Logs

Use `-Dhalo3mc.stalls=true` to include Java Flight Recorder samples in the frame log when investigating stalls. Basic frame summaries run by default.

`.\tools\dev.ps1 logs` prints backend/GPU info, WARN/ERROR counts, and recent frame summaries from `logs/latest.log` and `logs/halo3mc-frames.log`. `halo3mc-frames-before.log` holds the previous run.

## Already Shipped in remaster21 (pending playtest notes)

- Lobby & death flow (`Lobby.home`, `ArrivalMixin`).
- Gravity hammer brute invincibility fix at crash sites.
- Brute shield regenerator timing (8 s, one per site).

## Open Work (in priority order)

1. **Frame pacing.** Repeat the same route on Vulkan with camera movement and combat. Compare late frames and the 99th percentile against the previous build. Check terrain streaming and the integrated server together.
2. **Visuals.** Check missing textures, highlight clipping and fog transitions between zones. Verify sky alignment while walking with equipment and empty-handed.
3. **Gameplay.** Test inventory and mode restoration across map visits, then continue with enemy awareness and vehicle traversal. See [the engineering roadmap](PLAN.md#2d-mode--inventory-isolation).

Known quirk: the patrol test in `FrontierGameTest` ("nobody is left behind") has intermittently flaked in full runs while passing alone (passed in the Dec 28 full run). All campaign levels except The Covenant were only visually checked at one spot each.
