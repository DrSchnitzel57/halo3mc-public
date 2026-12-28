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
- Parallelize MP maps, campaign parts (~730), models (1,240), animations (237), textures (7,115), and sounds (11,149) using `ProcessPoolExecutor`.
- Add `H3EKFolder` adapter in `converter/h3ek/archive.py` to read already-extracted H3EK directories directly (zero decompression).
- Read `sfx.fsb` (+ `.info`) directly from Steam MCC (exact byte match to `H3EK.7z`), use Steam H3EK's bundled `bin/x64/7zr.exe` for fast archive extraction, and extract only the blocks needed by selected `--maps`/`--levels`.
- Algorithmic fixes:
  - Hoist `marks.Marks` out of the per-part loop in `journeys.py` and filter decals by part AABB.
  - Parse/cache `level.solids()` and `Solid.triangles()` once per section with AABB pre-culling.
  - Replace O(cells × tris) `_Book.put()` with `np.lexsort` grouping.
  - Fix O(L²) `lit()` lot loop and reuse `_strewn` for `build.light()`.
  - Vectorize `solids._corners()` / `Level.solids()` via `Block.array()`.
  - Decode cubemaps once instead of 3× in `mirrors.py`; keep FSB file handles open across tags in `sounds.py`; replace O(V³) convex hull in `hulls.py` with `scipy.spatial.ConvexHull`.
  - Lower `zlib` compression level (1–3) for `.look` files and avoid compressed temporary `.npz` files in `journeys.py`.
  - Remove duplicate `missions.write()` call between `library.py` and `journeys.py`.
  - Add `--maps` CLI flag alongside `--levels`.
- **Target:** ~15–25× faster (~10–20 min everything; ~2–4 min Core + starter pack).

### 3B. Conditional Native Kernel
- If full conversion still exceeds ~15 minutes after 3A, compile a small native kernel (C/Cython/Rust) for `_solid`/`_solid_quarters`, `_cut`/`_press`, and `bitmaps.decode` (targeting ~30–50× total, ~8–15 min everything).

### 3C. Standalone Windows GUI Setup `.exe`
- Build a self-contained Windows GUI executable (no Python, Java 25, or Gradle required by end users).
- Auto-detect Steam `H3EK` (`.7z` or extracted folder), Steam `MCC/halo3/fmod/pc` (with voice language selector), and Minecraft / PrismLauncher / Modrinth / CurseForge `mods/` folders (with manual Browse).
- Customizable checkboxes:
  - **Core Pack** (weapons, enemies, vehicles, Scarab, HUD, 4 starter MP maps, `control_room`)
  - Individual checkboxes for the other 20 MP maps
  - Individual checkboxes for all 9 campaign levels (re-runnable anytime to add more later)
  - Voice language picker + split-jar vs loose-folder output option
  - Guided/automatic installation of the matching 17.8 MB code-only `halo3mc.jar`
- Update the in-game missing-assets screen (`Rules.java`) to point players to the Setup `.exe`.

**Done when:** a fresh user with H3EK + MCC installed can run Setup `.exe`, customize packs, finish conversion quickly, and launch Minecraft straight into Halo 3.

---

## Milestone 4: "Halo 3.5" Open-World Survival Campaign, Live Cutscene Engine & Dialogue Overhaul

Build the open-world Halo Infinite-style Survival Campaign inside generated Minecraft worlds — cleanly separated from vanilla Singleplayer, driven by data, and told through live in-world cutscenes. See [STORY-NOTES.md](STORY-NOTES.md) for the complete 4-Act creative bible, cast, cutscene breakdown, and co-writing rules.

### 4A. Dedicated "Survival Campaign" World Mode
- Add a **"Survival Campaign"** button on the Halo main menu that creates and manages fresh random-seed Minecraft worlds specifically configured for the Halo survival campaign.
- Ordinary **"Singleplayer"** Minecraft worlds remain pure sandbox with optional Halo items/encounters and no forced story.

### 4B. Live In-World Cutscene Engine (Halo Co-op Style)
- Server-driven, data-driven cutscene runtime playing live inside the player's actual generated Minecraft world (preserving their biome, builds, weather, and active entities):
  - Smooth camera splines, entity-focus shots, and `.hka` camera tracks (building on `Stage.java` + `CutsceneCamera` branch in `CameraShoulderMixin` / `CameraZoomMixin`), with block raycast nudging so player-built walls never clip the lens.
  - Cinematic letterbox bars and fade in/out (`HaloVisor` / `HudCanvas`), synced entity choreography/animations, music, dialogue, and subtitles.
  - Watching players are invulnerable and input-locked, nearby hostile mob aggro and Creeper fuses freeze during scenes, co-op teammates are pulled into the shared scene together, and scenes support `"Hold Space/Esc to skip"`.

### 4C. Open-World "Halo 3.5" 4-Act Sandbox Campaign (Data-Driven)
- **Halo Infinite hybrid (zero forced day-timers):** Open-world activities (Covenant FOBs, AA batteries, Marine rescues, Flood Nests, HVT Brutes, mining/building) are freely playable anytime; major story operations & live cutscenes sit at marked landmarks (*Dawn* War-Table, Survey Spire, Nether Breach Gate, Slipspace Beacon, Cartographer Overlook, Citadel) that the player chooses when to activate, with optional world clears strengthening UNSC/Sangheili reinforcements and weakening Citadel defenses.
- **4-Act arc (full locked breakdown in [STORY-NOTES.md](STORY-NOTES.md), scripts in `tools/story/part7.txt` & `part8.txt`):**
  - **Act 1:** Orbital *Forward Unto Dawn* descent (`dawn_orbit`) → playable large *Dawn* wreck home base (`dawn_interior`, combat-ready immediately; Cortana has her own power) → Hatch/breach blocky-world reveal (`dawn_hatch`) → Brute fight → Adeyemi (*UNSC Level Best*) `radio` → First FOB Pelican drop (`fob_drop` + prototype Grappleshot tucked on crate; Marines wait until after `radio`).
  - **Act 2:** Survey Spire meeting with 16807 Humble Corner (`monitor` + `spire_leads`) → Gorvane's Relay Stronghold (`gorvane_relay`, clears jamming & reveals Brute "fire-realm" plan) → Sangheili Rally & Arbiter Reunion (`e_meet` + `e_arbiter` + `sangheili_ally`; lore-accurate: Arbiter was already aboard Adeyemi's *Level Best* joint task force) → Brute Scarab Yard (`scarab_yard_arrive`/`claimed`, hijack your own Scarab + unlock FOB Scarab repair/recall). Plus `nether_early_warn` if the player lights a Nether Portal early before the breach.
  - **Act 3:** Cartographer Overlook "Unveiling" twist (`secret` + `index_plan`) → Index Vault Breach (`vault_breach`: Gorvane's Brutes tunneled through the Nether, grabbed the Index, got ambushed by Flood inside the Nether, and lost the Index; Flood spill permanently into Overworld nights/Nests) → Nether Raid (`nether_raid_enter`, `nether_index_grab`, `nether_return`) to recover the Index.
  - **Act 4:** Combined-arms Citadel push (**"Two Scarabs!"** orbital drop `citadel_two_scarabs` vs. your captured Scarab + UNSC/Sangheili army) → Captain Gorvane gate boss (`citadel_gorvane_down`) → Control Room confrontation (`end` + `postgame_flood`) → post-game open sandbox (Flood/Brutes/Scarabs remain active) + Optional Side Op **"The Draft Void"** (pre-built End Slipspace Gate, zero grind, `draft_void_*`).
- Define acts, landmarks, milestones, and cutscenes in clean data-driven JSON so the campaign stays easy to expand and customize.

### 4D. Dialogue Engine Fixes & Voice Line Pipeline
- Fix `story/Moments.java`, `story/Story.java`, and `client/story/Talks.java`:
  - Strict priority queue (`Story/Cutscene > Tactical/Base Alert > Ambient Minecraft Banter`) and full-clarity radio/HUD audio for main story, Chief/Cortana, Adeyemi, and Monitor lines (never attenuated by NPC distance).
  - **Strict HUD visibility rule:** Never fire mob/world reactions just because something is nearby — require the target to actually be visible in the player's HUD/view frustum with unobstructed LoS, and re-validate right before playback (dropping stale queued lines if the player looked away).
  - Fix verified playtest cases: route `death` vs `death_nobed` by actual intact-bed respawn; route Pig / Cow / Sheep strictly by the mob in view; wire all new `part8.txt` MC 26.3/26.4 mob reactions, Flood-infected villagers, MC-vs-Halo fights, and Scarab pilot controls.
- Use `python tools/story/sheet.py <out_folder>` to export the filtered `New voice lines.txt` / `New voice lines table.csv` for single-batch VoxCPM2 generation (`converter/h3ek/recorded.py`).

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
- Add native gamepad/controller support (deadzones, Halo aim/aim-assist, vehicle & Scarab controls, menus, unfocused-window gamepad input routing).
- Build a clean multi-process LAN split-screen flow (two tiled client windows against an integrated/LAN server, split-aspect HUD scaling, auto P1 Chief / P2 Arbiter) delivering high FPS for both Campaign and Custom Games without refactoring ~30 client singletons into a single-JVM dual viewport.

### 5C. Overworld Visuals (Iris Shaders & Distant Horizons Compatibility)
- Scope specifically to **ordinary Minecraft Overworld worlds** (converted Halo maps stay on Halo's dedicated renderer so we don't rewrite ~50 pipelines).
- Audit and resolve FBO, depth, fog, and texture-unit interactions so Halo weapons, entities, vehicles, HUD, and the Halo ring sky composite cleanly alongside Iris Shaders and Distant Horizons on MC 26.4.

**Done when:** MC 26.4 + Vulkan runs smoothly at target FPS, two-player CouchCraft works on Campaign and Custom Games, and Overworld play works cleanly with shaders and Distant Horizons.
