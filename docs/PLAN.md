# halo3mc Roadmap & Engineering Plan

Agreed December 28, 2026, based on a full codebase audit across rendering, gameplay/AI, Scarab, campaign/story, converter/packaging, and split-screen tooling.

## Guiding Principles

- **Quality first, then performance:** Target 60+ FPS in heavy fights on an i9-9900 + TITAN X (Pascal) without sacrificing Halo 3 fidelity.
- **Keep vanilla Minecraft intact:** Ordinary Singleplayer worlds stay pure Minecraft sandbox unless the user opts into Halo items/encounters or launches a dedicated Halo mode.
- **Halo 3 tag fidelity:** Derive stats, behavior, and assets from Halo 3 tag data wherever available; document any feel-tuned overrides.
- **Single-repo workflow:** Code and docs live in `halo3mc-public` (`main`). Run `python tools/check.py --all` before every push. Only `private/` stays local.

---

## Milestone 1: Dev Loop, Split Standalone Jars & Automated GPU Verification

Make local builds, desktop→laptop playtesting, and automated visual/FPS checks fast and reliable before diving into fixes.

### 1A. Universal Asset Loader (Code-Only 17.8 MB Jar)

Implemented the shared client file source and resource-pack priority.

- Route the 8 client call sites bypassing `HaloFiles` through `HaloFiles.read()` / `HaloFiles.open()`:
  - `client/model/HaloModels.java` (`:40-53`, `:60`, `:127`)
  - `client/model/HaloTextures.java` (`:146`)
  - `client/hud/HudFile.java` (`:409`)
  - `client/hud/HudFont.java` (`:66`)
  - `client/menu/Stage.java` (`:202`)
  - `client/model/Shimmer.java` (`:73`)
  - `client/sky/HaloSky.java` (`:120`)
- Result: the 17.8 MB code-only jar loads seamlessly from split asset jars in `mods/`, `<gameDir>/halo3mc/assets/`, `resourcepacks/Halo3-Converted`, or `-Dhalo3mc.library` (no `pack.mcmeta` required, lock-free reads when loose).
- Clear `MapGround`, `MapThings`, and `Arenas.HAS` inside `Halo3MeshReloadListener.java` so newly added maps load on reload without restarting.

### 1B. Split Standalone Jars (Desktop & Laptop Friendly)

Installed and verified split jars in Prism. The previous combined jar is disabled for rollback.

- Add `localCoreAssetsJar` in `fabric/build.gradle.kts` to build a one-time standalone `halo3mc-core-assets.jar` alongside `halo3mc-maps.jar` and the 9 campaign level pack jars.
- Updating mod code on desktop or copying to a laptop becomes swapping a single **17.8 MB `halo3mc.jar`** in ~2 seconds instead of re-zipping/copying 2.2 GB every build.
- Keep `localAllInOneJar` (`-AllInOne`) optional on demand when a single combined jar is wanted.
- Update `tools/dev.ps1`: add `build-core-assets`, make `install` install the 17.8 MB code jar cleanly (with `-AllInOne` flag option), and keep `.jar.disabled` rollback backups.

### 1C. Native Windows GPU Visual & FPS Test Harness (`rigClient`)

The public benchmark runs with the development client. See [benchmark instructions](HANDOFF.md#repeating-the-gpu-benchmark).

- Wire `tools/rig/driver/src/rig/RigDriver.java` (already MC 26.3 / Java 25 ready) into a dev-only Gradle `rigClient` run (`1280x720` windowed on the local GPU, excluded from release/mod jars).
- Fix `RigDriver.java`:
  - Replace hardcoded `/tmp/shots/` (`:84`) and `/tmp/ground.txt` (`:346`) with `mc.gameDirectory`-relative paths (or `-Drig.shots=...`).
  - Fix `case "only"` token bug (`:282`).
  - Disable `pauseOnLostFocus` in `onInitializeClient()`.
  - Add a `bench <seconds>` step logging FPS + p50/p95/p99/worst frametimes.

Time a code-only installation and repeat the public benchmark on a second checkout.

---

## Milestone 2: Performance, Visual Fixes & Core Gameplay Polish (MC 26.3)

Fix the audited root causes slowing down maps, causing hitches/glitches, leaking inventories, hiding base markers, freezing enemies, and stalling the Scarab.

### 2A. Converted Map Performance (Floodgate & Heavy Campaign Levels → 60+ FPS)

First pass shipped in `cd756ea`. Map sorting, static material uploads, buffer ownership and vegetation batching have changed. Profile moving views and heavy fights before choosing further work.

- **Tier 1 (high-impact batching & upload fixes):**
  - [x] Keep opaque geometry grouped by pipeline when sorting.
  - [x] Cache static material uniforms and refresh them when texture gamma flags change.
  - Remove per-frame `new Key(...)` allocations (`MapLook.java:751`) and per-frame `MemoryUtil.memAlloc`/`memFree` churn across `HaloModelFeature`, `MapView`, `BlockMaterials`, `FxRenderer`, `HudCanvas`, and `HaloSky`.
  - Fix off-heap native buffer leaks (`memFree` in `close()`) in `HaloModelFeature.java:175-176` and `Runs.java:16-17`.
  - Fix `HaloModelFeature.java:272` prop instancing break (`HaloPropRenderer` per-instance inputs) and sort opaque draws by `(pipeline, model, material)` instead of `System.identityHashCode(material)`.
  - [x] Batch vegetation and reuse the sorted terrain depth list.
  - Profile mesh rebuilds during block edits.
- **Tier 2 (if Floodgate heavy spots remain below target after Tier 1):**
  - Consolidate streamed `near` `MapLook` chunk buffers into shared megabuffer / indirect multi-draw batches instead of per-`MapLook` `depth()`/`green()`/`draw()` loops.

### 2B. Overworld Hitches, Log Warnings & Tech Debt

The frame logger supports Vulkan, terrain searches stop earlier and the client uses normal OS thread priorities. Repeated gameplay hitches remain under investigation.

- [x] Add missing `flood_flesh.json` and `flood_growth.json` blockstates plus `halo_flesh.json` block model (generate blockstates/models in `tools/block_resources.py`; remove orphan `relay.json`).
- [x] Use `getChunkNow()` for collision lookups.
- Profile remaining array and buffer allocations during collision rebuilds.
- In ordinary worlds, only queue `BlockLook` dirty sections that actually contain `HaloBlock`s; prune `BlockLook.changed` on chunk unload; avoid permanently attaching Jolt `HullWorld` collision checks to every non-Halo Overworld entity far from Flood Nests.
- [x] Reject steep candidates early, reuse the height sample and release cached terrain references (`3f5c470`).
- [x] Make the continuous 100 Hz JFR `RecordingStream` in `client/Stalls.java` opt-in rather than always-on.
- [x] Remove priority pinning and limit the default worker cap to the client (`3f5c470`).
- Clean dead entries in `fabric/src/main/resources/halo3mc.accesswidener` (9 of 10 unused), unforce chunks in `FrontierGameTest` and `HaloScarabGameTest` cleanup, and migrate deprecated APIs (`makeMockServerPlayerInLevel`, Fabric `resource-loader-v0` → `v1`).

### 2C. Visual Bugs on Converted Maps

Guardian’s gray band came from an overlapping sky fog plane. The sky now shares the final world projection and honors View Bobbing. Validate remaining weather transitions and exposure issues.

- **Fog popping:** Fix `mixin/MapFogMixin.java:27-30` to check `FogType` instead of `environmentalEnd > 96.0f` (MC 26.3 rain/boss-bar fog clamps to exact `96.0f`, snapping thick `#c0d8ff` rain fog on/off between open sky and cover). Also handle `skyEnd`/`cloudEnd`, smoothly interpolate air/mist/fog across BSP zones in `client/map/Maps.java`, and fix `halo_mist.fsh:37` depth cutoff against `MapSky` reverse-Z.
- [x] Capture the final world projection in `GameRendererBobMixin` and use it in `MapSky` (`3f5c470`). Test movement with View Bobbing enabled and disabled.
- [x] **Glitching clouds:** Fix `mixin/CloudRendererMixin.java` to suppress vanilla clouds on converted Halo maps (`Arenas.mapOf(level) != null`).
- **Bland/white textures & exposure washout:** Fix the 4-layer terrain (`rmtr`) slot-type bug in `MapMaterials.like`, tighten `MapEye` / `Maps.open()` exposure caps and `halo_shown.glsl` highlight rolloff so bright surfaces don't desaturate to flat white, log missing textures clearly instead of silently falling back to solid white, and improve unbaked `HaloBlock` shading contrast.

### 2D. Mode & Inventory Isolation
- [x] Isolate every `"Look around"` (MP maps and campaign levels) and Campaign start with `Kept.take()` / `Kept.give()` across `Lobby.visit()`, `Lobby.start()`, `Lobby.home()`, `Lobby.quit()`, `Kept.java`, and `Matches.java` (verified by live `LobbyGameTest.visitsKeepTheHomeInventory` on `isolation` and `floodgate`):
  - Leaving any map restores the player's saved Survival inventory, slot, health, XP, game mode, and position cleanly.
  - `"Look around"` always starts fresh/empty in Creative.
  - Storied Campaign starts fresh in Survival so `Mission.fit()` issues only the mission's starting loadout.
- [x] Fix `Mission.again()` (`mission/Mission.java`) to call `stock.restock()` and `stock.resetScript()`.

### 2E. Overworld Bases, Enemy Alertness & Scarab Upgrades
- **Overworld bases & markers (`frontier/Frontier.java`):**
  - [x] Keep discovered bases/nests continuously marked out to `HEAR` until cleared, and require arrival (`TAKE` + 12 vertical blocks) before Supply Drops mark themselves `done`.
  - [x] Expire failed `rumour()` chunk checks (`retryAfter`, 60 s) instead of caching them permanently.
- **Enemy alertness (`mind/Brain.java`, `mind/Field.java`, `mind/Acts.java`, `mind/Habits.java`, `arms/Paths.java`, `entity/HaloMobEntity.java`):**
  - [x] Add natural idle scanning/look-around (±55°) for stationed guards (`holdsPost`).
  - [x] Emit walking/sprinting footsteps (not crouching) and moving vehicle noise to `Field.Noise`.
  - [x] Wake sleeping Grunts on footsteps and close approach/touch.
  - [x] Widen `overrunSite` aggro radius from 48 to 96 blocks so ranged/sniped Flood defenders react.
  - [x] Treat leaves as semi-transparent (`Paths.clearSight()`, up to 2 leaf blocks) and prioritize players ahead of passive mobs/villagers in the 6-stranger perception cap.
  - Keep Halo 3 tag damage/shield numbers as-is until playtested with the smarter AI.
- **Scarab traversal, IK fix & pilot controls (`motion/HaloLimb.java`, `scarab/`, `vehicle/HaloVehicleEntity.java`, `client/HaloVehicleCameraController.java`, `client/HaloInputHandler.java`, `client/Halo3Client.java`):**
  - [x] Fix 180° leg knee-joint flip on steep climbs (`HaloLimb` bends around rest mechanical hinge axis `hinge × way`; `ScarabPose` stabilizes near-zero hip swing and clamps over-reach ankle tilt to 40°; verified by `ScarabPoseTest`).
  - [x] Fix `ScarabWalk.java` climb-height deadlock (`settle()` checks requested `forward`, not decayed `speed`).
  - [x] Replace `Math.abs(rise)` with 3-lane median `uphill()` probe (`RouteTest`) so downhill slopes and single pillars don't halt the Scarab.
  - [x] Expand `ScarabGround.crumples()` (flowers, fences, walls, snow, ice, pumpkins/melons, lily pads, giant mushrooms) and fix wading height under plants/ice over water.
  - [x] **Auto top-turret (default OFF):** toggle with **`R`** while piloting (synced HUD toast). When enabled and pilot isn't holding LMB (1.25 s release grace), top turret autonomously engages nearby hostiles via `Battery.tick()`; holding LMB immediately takes manual control back.
  - [x] **Momentary front-cannon zoom:** hold **`C`** (or Middle Click) while piloting to smoothly glide the camera onto `"primary_trigger"` with 1.55× FOV zoom and scaled mouse sensitivity; releasing glides smoothly back to full piloting view.

**Done when:** all unit tests + GameTests pass, `rigClient` screenshots confirm fog/sky/clouds/textures/Scarab fixes, Floodgate FPS meets target, and the build installs cleanly in Prism for playtesting.

---

## Milestone 3: Fast Converter (15–50× Speedup) & Public One-Click Windows Setup `.exe`

Eliminate multi-hour conversions and remove Python, Java 25, Gradle, and manual CLI steps for end users.

### 3A. Converter Speed Optimization (Pure Python/NumPy + Multiprocessing + `7zr.exe`)
- [x] Parallelize MP maps, campaign parts, models, animations, and textures using `ProcessPoolExecutor` / `ThreadPoolExecutor` (`--workers`).
- [x] Add `H3EKFolder` + `open_kit()` in `converter/h3ek/archive.py` to read already-extracted H3EK directories directly (zero decompression).
- [x] Read `sfx.fsb` (+ `.info`) directly from Steam MCC (`--sfx` / auto-detected next to `--voices`), use Steam H3EK's bundled `bin/x64/7zr.exe` for fast archive extraction, and filter `heavy.txt` to skip unselected `--maps`/`--levels`.
- [x] Algorithmic fixes: hoisted `marks.Marks` out of per-part loop in `journeys.py`, replaced O(V³) `grow()` in `hulls.py` with `scipy.spatial.ConvexHull`, decoded cubemaps once + `argpartition` in `mirrors.py`, kept FSB file handle open in `sounds.py`, fixed O(L²) `lit()` accumulation in `masonry.py`, lowered `packed.py` zlib level to 3, uncompressed scratch `.npz` in `journeys.py`, and added `--maps` CLI flag.

### 3C. Standalone Windows GUI Setup `.exe`
- [x] Built standalone Windows GUI (`installer/setup_gui.py`, `installer/detect.py`, `installer/packager.py`, `installer/build_exe.ps1`) auto-detecting Steam `H3EK`, MCC `fmod/pc` (all 6 voice banks + `sfx.fsb`), and Prism/Minecraft/Modrinth/CurseForge `mods/` folders, with pack checkboxes, split-jar vs loose-folder packaging, and safe `.jar.disabled` main-jar install.
- [x] Updated the in-game missing-assets screen (`Rules.java`) to point players to halo3mc Setup.

**Done when:** a fresh user with H3EK + MCC installed can run Setup `.exe`, customize packs, finish conversion quickly, and launch Minecraft straight into Halo 3.

---

## Milestone 4: "Halo 3.5" Open-World Survival Campaign, Live Cutscene Engine & Dialogue Overhaul

Build the open-world Halo Infinite-style Survival Campaign inside generated Minecraft worlds — cleanly separated from vanilla Singleplayer, driven by data, and told through live in-world cutscenes. See [STORY-NOTES.md](STORY-NOTES.md) for the complete 4-Act creative bible, cast, cutscene breakdown, and co-writing rules.

### 4A. Dedicated "Survival Campaign" World Mode
- [x] Added **`SURVIVAL CAMPAIGN`** button on Halo's main menu (`MainMenu.java`, `CampaignWorld.java`) creating/resuming isolated random-seed Survival Campaign worlds while leaving ordinary Singleplayer worlds pure sandbox.

### 4B. Live In-World Cutscene Engine (Halo Co-op Style)
- [x] Built server-driven, data-driven live cutscene runtime (`cutscenes.json`, `CutsceneSpec.java`, `Cutscene.java`, `LiveCamera.java`, `CutsceneScreen.java`) with smooth multi-shot camera splines, wall-clipping raycast nudge, letterbox bars & fade in/out, title card, live subtitles, co-op invulnerability, frozen nearby hostile aggro/Creeper fuses, and `"Hold Space or Esc to skip"`. *(Next layer: custom set-piece structures & scripted NPC/Pelican choreography + live visual check.)*

### 4C. Open-World "Halo 3.5" 4-Act Sandbox Campaign (Data-Driven)
- [x] Built data-driven `campaign.json` + `Campaign.java` director (zero forced day-timers, HUD landmark markers, Marines gated until after `radio`, early Nether portal warning `nether_early_warn`, Nether Index raid, FOB Scarab recall `/halo3 campaign scarab`, **"Two Scarabs!"** Citadel drop, Control Room finale, post-game sandbox, optional Draft Void End side op, plus `/halo3 campaign` commands).

### 4D. Dialogue Engine Fixes & Voice Line Pipeline
- [x] Priority queue (`Rank.STORY` preempts waiting ambient banter), full-clarity HUD/radio playback for main story cast (`Talks.java`), strict HUD visibility rule (`Moments.sees()` requires `dot > 0.74` + clear LoS), `death` vs `death_nobed` bed check, exact `pig`/`cow`/`sheep` routing, and all `part8.txt` MC 26.3/26.4 mob sights wired. *(Pending: importing the 152 VoxCPM2 voice files to `.hks` once ready.)*

**Done when:** Survival Campaign launches fresh isolated worlds from the menu, plays live skippable co-op-safe in-world cutscenes at player-chosen milestones across all 4 Acts, runs clean contextual/audible dialogue, and has an extensible JSON schema ready for additional scenes and voice lines.

---

## Milestone 5: Vulkan & MC 26.4, CouchCraft Split-Screen & Overworld Visuals (Shaders / Distant Horizons)

### 5A. Vulkan & Minecraft 26.4 Upgrade
- Fix Vulkan compatibility across the Halo renderer:
  - Flip Y-axis handling for Vulkan top-down viewport/frag coordinates in `halo_cast.fsh`, `halo_camo.fsh`, `halo_mist.{vsh,fsh}`, `halo_beyond.fsh`, `halo_hud.{vsh,fsh}`, `halo_effect.fsh`, and `MapSky.java:178-179`.
  - Wire `Runs.java` to `multiDrawDirectInterleaved` (`VK_EXT_multi_draw`) instead of falling back to per-part `drawIndexed`.
  - Resolve `early_fragment_tests` + `discard` in `halo_ground.fsh` / `halo_model.fsh` and the `Normal.w` unnormalized-short trick in `halo_map.vsh:61`.
  - Migrate `FrameLog` GPU timestamps to RenderPearl `GpuQueryPool` so dynamic FX throttling works on Vulkan, and reduce `TEXEL_BUFFER` `VkBufferView` churn.
- Back up worlds before testing/upgrading to **MC 26.4** (worlds don't downgrade), update Fabric Loader/API/Loom/Mixins (including `TextureUnitsMixin`, `LevelRendererMapMixin`, `EntityRenderDispatcherMixin`, `GameRendererFxMixin`, `ItemPictureMixin`, `FigureMixin`), and verify both Vulkan and OpenGL.

### 5B. CouchCraft (Controllers & Multi-Process Split-Screen)
- [x] Added native SDL3 gamepad support (`Gamepad.java` + `GamepadTest.java`: radial deadzone, nonlinear Halo aim curve, subtle hostile aim-assist slowdown, zoom scaling, unfocused-window polling, vehicle & Scarab pilot controls).
- [x] Built multi-process LAN split-screen window tiling (`SplitScreen.java` via `-Dhalo3mc.split=top|bottom|left|right`, `pauseOnLostFocus=false`, P1 Chief / P2 Arbiter) + `tools/splitscreen.ps1` launcher.

### 5C. Overworld Visuals (Iris Shaders & Distant Horizons Compatibility)
- [x] Added zero-dependency reflection compat layer (`Compat.java`, `MapFogMixin.java`) keeping Halo's Overworld ring sky enabled per owner preference and guarding Distant Horizons Overworld fog. *(Live Complementary Unbound + Iris test pending Iris's 26.3/26.4 RenderPearl/Vulkan release.)*

**Done when:** MC 26.4 + Vulkan runs smoothly at target FPS, two-player CouchCraft works on Campaign and Custom Games, and Overworld play works cleanly with shaders and Distant Horizons.
