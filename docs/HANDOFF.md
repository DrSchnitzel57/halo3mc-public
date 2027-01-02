# Where things stand

The active Prism build uses **`halo3mc.jar` plus `halo3mc-core-assets.jar`**, the multiplayer map pack and nine level packs. The latest local playtest applies the eight engine classes from `3f5c470` to the previous installed jar. Its bundled story resource therefore differs from a fresh build of main. The installer saved the previous code jar as a disabled rollback.

See [PLAN.md](PLAN.md) for what comes next and what the owner decided.

## Since January 2

- **Fights** (`mind/Lines`): whoever holds a place meets you in front of it, sends two round the side, falls back at 60 % and makes a last stand at a third; whoever comes for
  one comes in bounds, Jackals and heavy guns behind the others. Story squads get it through `Chapter.guard` and `Chapter.push`, wild places by themselves. `-Dhalo3mc.lines=true`
  writes down what is decided.
- **Talk in battle** (`mind/Chatter`): about fifty of Halo's own occasions that nobody spoke at before. The rig's step `ears` prints every word.
- **Things to find**: thirteen skulls (`combat/Skulls`, each about one kind of place, always at the highest spot; Halo settings > Skulls, or `/halo3 skull <id> on|off|find|lay`), and six
  recorders of a pilot (`story/Recorders`, text in `tools/story/9_recorders.txt`); whoever has heard all six meets her at a base of ours.
- **Scenes**: how people stand and point comes from `films/ways.txt`, a table of small moves of Halo's. `client/film/Clearing` plays a scene in the dark first and hides wild blocks
  that would stand in somebody, on the watcher's side only. Footsteps, rumble and blasts come by themselves. `Lens.choose` looks for a place from which a face can be seen.
- **Mouths**: a face is a mood plus shapes; the mood shuts the mouth. Our people wear it always (`Lips.lids`), Halo's own scenes only while somebody speaks.
- Mission 2 and the Outbreak are built anew, see [PLAN.md](PLAN.md).

## Since January 1

- **Everything is on Minecraft 26.4.1.** Test on the real 26.4.1 and on nothing else.
- **The cutscene engine** (`client/film/act`) makes up how people act and where the camera stands; 30 scenes are written for it. [CUTSCENES.md](CUTSCENES.md) has every word, what was
  measured of Halo's own scenes, and how one is ready before it is wanted (`Soon`). The same acting goes on in play (`InPlay`) and before and after a match (`Curtain`).
- **The campaign has been played through by a machine** that walks to the golden mark, beats whoever is in the way and says where it got stuck. It cannot drive a Scarab, shoot at a core that
  opens for a moment, or take controls; those were tried by hand. Whether it is fun nobody has told yet but the owner.
- **All missions have been gone through on 26.4.1**, up to the ending and The First Draft. What that run cannot do: drive a Scarab, take its controls, hit its core. Nobody has done those
  on 26.4.1 yet but by command.
- **A scene may play anywhere.** `Cutscene.eyes` has the land there sent to whoever watches while he stays where he is (`SceneEyesMixin`); nobody fights near one (`Cutscene.quiet`).
  The film's -z is where whoever stands there looks, so blocks put down for a stage at -z want `Stand(at, 180)`.
- **`/halo3 campaign mission N`** counts the steps of `campaign.json` from 0, leaves the ship behind and makes that mission and all after it new again. `goal N` jumps within one.
- **In a match everybody wears armour that takes paint** (`Halo3Models.player`); the Chief's own does not.
- **Water in ordinary worlds** mirrors what is above it, in `halo_day.fsh`: it is known by the height of its surface within the block and by its colour.
- **Lines that are only words yet:** `tools/story/to_record.txt`. He has a page with them and with 34 recordings that may have come out in somebody else's voice.
- The made-up land beyond the chunks is gone. Distant Horizons does that, and Halo's sky goes with it.

## Start here (Dec 31)

The owner moved his drive into another computer on December 31. The chat before this one could not reach it, so everything since `28c0bd4b` was made and
tested away from it. A chat that can reach it does this first:

1. `git pull`, then `tools/dev.ps1 check`. Only one chat works on the repository at a time.
2. The other computer has the same processor, graphics card and driver as before (i9-9900, TITAN X Pascal, 582.78), so earlier measurements still compare.
   Memory and monitors have not been looked at. **Never restart it, and change nothing in Windows' security**: he is often away and reaches it remotely, and
   its drive is encrypted.
3. Build the current version and **ask before putting it into his game**. He plays `7e832492` since the evening of December 31. Change nothing but the `mods` folder,
   never his Minecraft settings, never his worlds, and keep the old jar as `.jar.disabled`.
4. Play it and look at it, in a new world: a match with 11 bots on Guardian (do they run evenly?), split screen with Couchcraft and two controllers, a
   cutscene with one and with two players, a controller in every menu, the setup's exe from the latest `build` run.
5. Then the rest of Phase 1: two games over the network, and the benchmarks.

He wants it done from end to end without being asked about details, quality before speed, no helper agents, and short plain messages with pictures.
All four scripts are approved. Before the cutscene engine and the crash are built he gets a detailed plan to read; he asked for one.

## Phase 1 so far (Dec 30)

Builds and unit tests pass on GitHub for 26.4.1, and the setup's exe passes its own checks on Windows (`28c0bd4b`). None of it has been tried in
the game yet, and the game tests have not been run.

The scripts of all four acts are Claude docs; PLAN.md says which of them the owner has approved. Nothing is built or recorded before he says so.

- **Setup.** The converter runs in a process of its own (`installer/job.py`), tells the window how far it is, and can be stopped and gone on with; files are
  written whole (`converter/h3ek/files.py`). `space.py` checks the disk, `fabric.py` gives the Minecraft Launcher a profile with Fabric and Fabric API, and
  `selftest.py` is what the exe checks about itself on GitHub (job `setup`). A core conversion gave the same content as the converter before it.
  Not done yet: a whole installation by a person on Windows.
- **Safe worlds.** `story/Site.java` finds a way to face where nobody has built, or the scene builds nothing. `cutscenes.json` can name the talks a
  scene says (`talks`), so the ending is told one way. `SiteGameTest` has not been run yet.
- **Controller.** `Gamepad` is read once a picture and works the player's own keys; `PadMenu` drives every screen as mouse and keys; `Act` and
  `PadSettings` have the buttons and `config/halo3mc-controller.json`; `PadRules` is its page in Halo Settings. Nobody has held a controller to it yet.
- **Split screen, first part.** Couchcraft (the fork by JCruzGhy runs on 26.4.1, with Sodium and Iris) has the panes, the profiles, the controllers and one
  client for everybody. We are only guests in it: `client/couch/Seats.java` changes every static that belongs to a player over when Couchcraft goes from
  one to the next, and `mixin/couch` gives a Spartan Halo's buttons. `SeatsTest` refuses any new static that is in neither of the two lists.
  **It runs.** `.github/workflows/couch.yml` plays `tools/couch/HaloSuite.java` in the real game with two virtual controllers on every push: walking, shooting,
  scopes, hooks, one Warthog, the bag, dying. No Halo files there, so it says nothing about how anything of Halo's looks; `tools/couch/arms.json` has two
  invented guns. Read a run with `gh run view --log`: the pictures are in it as text (`tools/couch/report.py`).
  What it found: joining crashed the game. Found by reading after that, not seen in the game: all animations would have begun again twice a picture, and
  the visor, muzzle flashes, camouflage, shields, light and announcer were shared. Sounds and story lines are heard once now (`sound/Copies`, `Talks`),
  and everybody hears from where he is. `couch-shared.txt` lists what may stay shared; a test refuses anything new until somebody has looked at it.
  Still to look at, with Halo's files on the owner's computer: how it looks and how fast it is, two players in different dimensions with a Halo map in one of
  them, and three players (their panes differ in size, so textures of that size are made again for each of them).
- **Scenes with several.** `story/Audience` lets them begin together and end when all have asked to skip. Over the network everybody sees the scene on his
  own screen; on one couch it has the whole window, as in Halo (`Seats.oneScreen`, `CouchWindowMixin`), and everybody's button still counts.
- **Bots ran jerkily.** Found with Guardian and 11 bots on 26.3: they moved evenly on the server, but 17 of 100 ticks they were drawn standing still, and 12
  jumping. They are told of every tick, and for such bodies Minecraft keeps nothing in hand when a tick's news comes late. `entity/Trail` keeps one tick in
  hand (`Follows`); after it, less than one in 100. The same for all Halo creatures and for other players (`OthersTrailMixin`). Two more things twitched:
  animations ran on the world's clock, which the server corrects every second (`HaloAnimClock` counts pictures now), and steps were climbed in one tick
  (`Steps`). `HaloSuite.bots` keeps watch over it. Nobody has seen it on a real screen yet.
- **First live test on the owner's computer (Dec 31).** `tools/dev.ps1 live` plays by itself and leaves logs and pictures in `fabric/run/rig/live`. Bots run as
  evenly as on the server, on Guardian and in the savanna. It found a crash: Fabric tells of a disconnect on the thread of the network, and leaving a match
  took it apart in the middle of a tick. Now `ServerPlayerEvents.LEAVE` and `client/Farewell`; `check.py` refuses the other one. `spire_meeting` had its
  camera in a tree; `Site` looks for a clear view now. Speed was measured with VSync on, so it says nothing yet. A chat reaches the computer's files, but
  runs nothing there until virtualization is on in its BIOS.
- **The cutscene engine plays Halo's own scenes (Jan 1).** The end of Halo 3 runs with Bungie's camera, actors, light and rooms; see [CUTSCENES.md](CUTSCENES.md).
  Files converted before need `--films` once. Models with many bones name them per mesh (`per mesh node map`), which Cortana showed first, and her skin is a
  shader of its own (`hologram`). Not in it yet: what is mirrored in the visor, Halo's subtitles, and our own scenes, which are to use the same engine.
- **All voices are new (Dec 31, night).** `tools/story` is what is said, `tools/story/script.py --use` writes it into the game, and all 1,148 lines have
  the owner's recording; the 553 old ones are gone. Send a line anew: `python -m converter.h3ek.recorded <folder>`. `old_campaign.txt` lets the campaign
  that is in the game speak with the new lines until its missions are built; it goes when they are. `Story.Rank.ALERT` is for warnings and great endings, which wait less. Long speeches are paged.
- **Halo's health** (`HaloHealth`, rule `HALO_HEALTH`): no hearts, no hunger, the body mends by itself. In the campaign whoever dies keeps his things and wakes up at the nearest
  base or in his bed (`story/Together`). Whoever reads where somebody died asks `getLastDeathLocation`: after a respawn the dead one has already been moved.
- **`/spawn`** (`HaloSpawn`) brings anything anywhere. An owned Scarab is hurt by heavy weapons only and mends (`HaloScarab.heavy`, `mends`).
- **Before anybody joins** both games compare versions and maps (`net/Hello`). The number is made from the shape of all messages and from the script, so nobody has to
  think of raising it.
- **Medals** that were missing: Bulltrue, Hijacker, Skyjacker, Wheelman; and "Sudden death". MCC's own extra medals stay out.
- **Hints** (`hud/Hints`): one line the first time a button helps. **Quick play** in the lobby.
- **Bots** walk the last steps to what they want, share the work at a bomb, watch from posts, give up on what they cannot reach, walk out of lifts, and drive their tanks round.
- **Mac:** `mac.yml` plays the couch suite on GitHub's Mac over Vulkan and MoltenVK, 57 of 57. Without Halo's files hardly any of our shaders is drawn with there.
- **Online:** `online.yml` runs a real server and two real games (`fabric/src/online`, `tools/online/play.sh`), once with 40 ms on every way.
  Both slow workflows start by hand (`gh workflow run`), or when their own files change.
- **Speed:** `tools/dev.ps1 speed` on the owner's computer: fights with 16 and the largest levels, without VSync, at 1080p and on the whole screen. Not run yet.
- **Halo's sun on ordinary worlds** (`client/fx/Daylight`, `halo_day_mask.fsh`, `halo_day.fsh`, switch in Halo Settings kept by `client/Looks`): no block is drawn twice for it. The land is
  a field of 256 by 256 columns that follows the camera, and shadows are found by walking through it towards the sun. Off under a shader pack.
- **Shader packs (Iris).** The owner plays with Sodium, Iris and Complementary. Iris hands every body in a second time for its shadows, placed as the sun sees it; whatever keeps
  the place of a body for later (`Shimmer`, `Camo`, `FxModels`) must ignore that one (`Compat.irisRenderingShadowPass`). `online.yml` has a job with all three, `dev.ps1 live -Shaders`
  does it with Halo's files. The flashlight and many small particles are still wrong there; that can wait.
- **Machines over a network** (`vehicle/Track`): each word of the server says which tick it is about, and the machine is shown at an even moment. Bullets are judged by what the
  shooter saw (`arms/Claims`), so a slow line costs nothing there (tested with 40 ms each way: 12 of 12 hits on who stands or walks); slow shots (plasma, rockets) fly on the server and have to be led.
- **Freezes of 18 to 23 ms at the first explosion, the first shield, the first smoke** were shaders being built when first drawn with (his log of Dec 31 has six of them in five
  minutes). `GpuPass` keeps in `config/halo3mc/shaders.txt` what was ever needed and builds all of it behind the loading screen (46 in about a second); `expect` names those
  that will be needed. New pipelines have to come from `GpuPass.build`. `logs/halo3mc-frames.log` now says what a late picture was "held up by".
- **Hits over a slow line:** `arms/Past` keeps where everybody was in the last second, and a claimed hit is judged there.
- **Friends** have a line of their own in the lobby; Minecraft 26.4.1 can only open a game to the same network (scopes OFF and LAN), so a friend elsewhere needs the port or a tool.
- **Next:** green runs, merge, the owner installs, his computer measures (`dev.ps1 speed`), then the cutscene engine.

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

## Latest handoff (Minecraft 26.4.1 + Native Vulkan Port & Scarab Biome-Matched Drop Blast)

- **Minecraft 26.4.1 + Fabric Loader 0.20.1 + Fabric API `0.170.1+26.4.1` + Gradle `9.9.4` / Loom `1.20.2` (`fabric/build.gradle.kts`, `fabric.mod.json`, `halo3mc.accesswidener`, `GpuPass.java`, and all client/server/test/mixin sources):**
  - Full RenderPearl / Blaze3D 26.4.1 Vulkan port: added `GpuPass.java` (dynamic `RenderPassLayout` cache matching exact attachment formats + `RenderSystem.getCompiledPipeline`), updated all 14 rendering classes to `com.mojang.blaze3d.pipeline.RenderPipeline`, `core/screentriangle`, non-blocking `GpuFence` readback (`MapEye`), and `LevelRenderEvents.AFTER_RENDER_PASS` (`Halo3Client`).
  - Fixed `Shadows.java` Vulkan texture hazard (sampling mip `level - 1` while rendering mip `level` of the same texture) via a dedicated shared `scratch` mip chain copied into each cascade.
  - Integrated `HaloSky` directly into Minecraft 26.4.1's `SkyRenderer.render` (`targets.sky` color-only pass + `COLOR_DEPTH` fallback) so **26.4.1 Improved Fog** automatically blends distant Overworld hills/trees seamlessly into Halo's ring, volumetric clouds, and rainy skies, while skipping `blitSky` on Halo maps and skipping redundant vanilla clouds.
  - Ported all 26.4.1 vanilla/Fabric APIs (`Math.clamp`, `NoiseColumn`, `ChunkGenerator`, `BlockSoundSets`, `camera.getFogType()`, `Screen.extractRenderState(GuiGraphicsExtractor)`, `CommandPermissionLevels`, MC command argument/suggestion types, `EntityRenderers.register`, `FirstPersonHandsMixin`).
  - Split asset packs (`halo3mc-core-assets.jar`, `halo3mc-maps*.jar`, 9 level packs) have no Minecraft version lock (`depends: { halo3mc: "*" }`) and carry straight over to 26.4.1 untouched.
- **Scarab orbital crash-down biome tinting (`FxParticles.java`):**
  - Inspects the ground block beneath `100pb_scarab_orbital/_particles/*snow*` emitters: keeps snow white on snow/ice biomes, tints to rich dirt/grass earth, desert sand, red terracotta, stone dust, or Nether ash on non-snow biomes.
- **Verified on MC 26.4.1 Vulkan (TITAN X Pascal, Vulkan 1.4.312 NVIDIA 582.78):**
  - **265/265** unit tests (`gradlew test`), **161/161** live-server GameTests (`gradlew runGameTest`), `tools/check.py --all`, converter tests.
  - Live Vulkan GPU captures inspected visually: **Floodgate** (`60.01 FPS`, `16.74 ms p50`, `19.76 ms p95`), **Guardian** (`60.00 FPS`, `11.09 ms p50`), Overworld **opening cutscenes** (`dawn_orbit` + `dawn_interior` + playable hangar deck walkout + `HaloSky` + Improved Fog), and **Scarab** exterior + cannon/turret 2.2× visor scopes.
- **Sodium (`0.9.4+mc26.4`) + Iris (`1.12.5+mc26.4.1`) + Complementary Unbound (`r5.10.1`) Vulkan compatibility (`Compat.java`, `HaloModelFeature.java`, `HaloSky.java`, `halo_sky.fsh`, `HaloFPRenderer.java`, `FirstPersonHandsMixin.java`, `GameRendererFxMixin.java`, `SkyRendererMixin.java`, `CloudRendererMixin.java`, `LevelRendererMapMixin.java`, `Halo3Client.java`):**
  - Zero compile-time dependency on Iris (cached reflection in `Compat.java`).
  - Defers Halo world models (`HaloModelFeature`) and `FxRenderer.world()` past Iris's G-buffer/shadow `WorldRenderPass` (`Compat.irisOverridingPass()`), eliminating all `Skipping draw: no Iris shader mapping` warnings, then composites Halo's Ring + Threshold gas giant (`HALO_RING_OVERLAY`, with daytime atmospheric sky veil + horizon fade), all Halo PBR world models, Halo dynamic shadows/muzzle lights/camo/shield shimmer/particles natively right after `finalizeLevelRendering()` using Iris's intact reverse-Z depth buffer on `mainRenderTarget()`.
  - Routes first-person Halo weapons & Master Chief gauntlets natively into `GameRenderer.renderItemInHand` when holding Halo gear while keeping Iris's shaded vanilla hands for ordinary Minecraft items.
  - Automatically suspends Iris's in-memory dimension pipeline inside Halo 3 maps (`Compat.syncIrisForDimension`) without touching `iris.properties`, and restores Iris automatically on return to Overworld/Nether/End.
  - Live Vulkan GPU verified on TITAN X with Sodium + Iris + Complementary Unbound `r5.10.1` active: Overworld `opening` (*Forward Unto Dawn* orbit + hangar bay + frigate shadow onto sunlit Complementary terrain), `pilot` (Scarab + HUD + both 2.2× visor scopes + softened Halo Ring veil), and **Floodgate** (`56.95 FPS`, `16.48 ms p50`) + **Guardian** (`56.93 FPS`, `16.46 ms p50`) auto-suspending Iris to pure native Halo 3 Vulkan rendering with zero errors.

## Previous handoff (Survival Hotbar match toggle, non-technical Setup/README & real Halo 3 cutscenes on MC 26.3)

- **Custom Games & Battle Royale Inventory/HUD toggle (`Setup.java`, `MatchView.java`, `MatchNet.java`, `Matches.java`, `Pack.java`, `MatchClient.java`, `Halo3Client.java`, `LobbyScreen.java`).**
  - Added `Inventory & HUD: Classic Halo (2 guns) / Survival hotbar` rule to both **Battle Royale** and all **Custom Games** in `LobbyScreen` (defaults to Classic 2-gun Halo).
  - When **Survival hotbar** is selected: removes the 2-gun / 2-grenade cap (`Pack.touchSurvival`), lets `E` swap fill any open hotbar slot (0–8) or swap the active slot, stops `MatchClient.tick` from clamping scroll wheel to slots 0–1, and keeps the full Minecraft 9-slot hotbar + Survival HUD visible (`Halo3Client`).
- **Non-technical player install flow (`README.md`, `installer/setup_gui.py`, `installer/detect.py`, `installer/packager.py`).**
  - Rewrote `README.md` with a player-first 3-step Quick Start modeled after Project Reclaimer (no Prism/Python/JDK/terminal required once `halo3mc-setup.exe` is built), covering Official Minecraft Launcher (Fabric Installer), Prism Launcher, Modrinth App, and CurseForge.
  - Updated `installer/setup_gui.py` to always offer a fallback export folder (`Desktop\halo3mc-mods`) if no launcher is detected yet, auto-copy `halo3mc.jar` from next to the exe/cwd/build dir, and show clear post-install Fabric instructions.
- **Classic clean Halo 3 main menu + normal Create New World toggles (`MainMenu.java`, `PauseButtons.java`, `HaloSettings.java`, `Campaign.java`, `Story.java`).**
  - Restored Halo 3's classic main menu (`CAMPAIGN` → normal Minecraft Select World / Create New World).
  - Added **`Halo Campaign: ON/OFF`** and **`Cutscenes: ON/OFF`** toggles directly on Minecraft's normal **Create New World** screen (both default **ON** for Survival AND Creative worlds!) plus `Rule.CAMPAIGN` & `Rule.CUTSCENES` in `HaloSettings` and a Pause-menu `Halo settings` button so existing/imported worlds can toggle campaign and cutscenes anytime.
- **Authentic Halo 3 ships & props in all 16 live cutscenes (`CutsceneStage.java`, `HaloProp.java`, `HaloPropRenderer.java`, `CutsceneScreen.java`, `cutscenes.json`).**
  - The opening uses the final level's intact `trench_frigate` model and hangar collision. The permanent prop is tracked at the playable deck. No blocks or separate wrecked Pelican are placed at spawn.
  - See [cutscene authoring and verification](CUTSCENES.md) for playback, motion tracks and test commands.

### Dec 28 playtest follow-up (fixed & live GPU verified)

- **Playable *Forward Unto Dawn* opening & cutscene overhaul (`LandingBay.java`, `CutsceneStage.java`, `CutsceneSpec.java`, `Cutscene.java`, `CutsceneScreen.java`, `HaloProp.java`, `HaloPropRenderer.java`, `HullSpec.java`, `cutscenes.json`, `docs/CUTSCENES.md`):**
  - Replaced exterior frigate/pelican spawn with Halo 3's intact `trench_frigate` (`frigate` + three `frigate_shaftback` lifts) and full hangar collision (`"main"` permutation intact). `dawn_orbit` animates the ship descending from the sky onto a hillside landing bay, chains into `dawn_interior` inside the aft hangar bay, and hands control to Chief directly on the playable hangar deck to walk out past the sill.
  - Added client chunk/entity warming before starting dialogue, session-scoped cutscene end packets, and clean `HaloSound.stopDialogue()` preemption.
  - Live GPU verified on TITAN X: `opening` (`dawn_orbit` + `dawn_interior` + 31-block hangar deck walk out), plus `scarab_yard`, `nether_early_warn`, `cartographer_secret`, `citadel_gorvane_down`, `control_room_end`, and `draft_void_gate` (all 16 cutscenes verified across live runs).
- **Scarab 2-weapon swap & 2.2× Head/Turret Optic Scope (`HaloVehicleCameraController.java`, `HaloInputHandler.java`, `HaloVisor.java`, `HaloScarab.java`, `ScarabMind.java`, `Helm.java`, `Gamepad.java`, `MouseSensitivityMixin.java`, `HaloScarabGameTest.java`):**
  - Scrapped over-the-shoulder zoom. Built a 2-swappable-weapon layout (Mouse Wheel / `R` / Gamepad `Y` or D-Pad Up swaps between **Focus Cannon** and **Top Plasma Turret**; `LMB` fires active weapon; `RMB` / `LT` / `RS` toggles **2.2× weapon optic scope** with Halo 3's targeting visor HUD and rangefinder).
  - Focus Cannon scopes from a clean exterior **forward head-brow optic** clear of the mandible plates (auto-elevating to the dorsal crown optic if looking past ±52° off-axis); Top Plasma Turret scopes from an unobstructed **360° dorsal crown optic** (`+9.8` blocks above `gun`, clearing the turret cowl completely).
  - Automatic top turret runs only while Focus Cannon is active; selecting Top Plasma Turret disables automation immediately even while idle. Live GPU verified (`pilot-overview.png`, `pilot-cannon.png`, `pilot-turret.png`).
- **Halo steady camera (`GameRendererBobMixin.java`, `HaloInputHandler.java`):**
  - Restored `suppressViewBob` when holding Halo gear, riding Halo vehicles, or inside Halo maps so Halo's weapon walk animation runs with a steady Halo 3 camera (no Minecraft head bob), while keeping `halo3mc$levelProjection` so the sky stays synced for hurt shake and vanilla items.
### Next Agent Checklist (What Still Needs Testing & What's Next)
1. **Quick live verification items (not yet live-tested):**
   - Check the landing on varied seeds, low render distance and co-op joins. See [CUTSCENES.md](CUTSCENES.md).
   - Live playtest of **Create New World** toggles (`Halo Campaign: ON/OFF`, `Cutscenes: ON/OFF`) in both Survival & Creative worlds, and **Custom Games / Battle Royale → Rules → Inventory & HUD: Survival hotbar**.
   - Physical USB/Bluetooth **controller feel test** (`Gamepad.java` per-frame look, aim-assist, RS zoom, Scarab controls).
   - Build & smoke-test the standalone Windows **`halo3mc-setup.exe`** via `.\installer\build_exe.ps1` (PyInstaller).
2. **Minecraft 26.4 + Vulkan upgrade (Milestone 5):**
   - Owner confirmed no 26.3 worlds need to be preserved — safe to upgrade `fabric/gradle.properties` (`minecraft_version`, `fabric_loader_version`, `fabric_api_version`, Loom) from MC **26.3 → 26.4** as a dedicated isolated commit/branch once Prism is updated to 26.4.
   - Verify OpenGL + Vulkan rendering on Guardian, Valhalla, and Floodgate (`MapBenchmark` with `-Drig.walk=true`), keeping `HaloSky` ON in Overworld worlds per owner preference.

## Previous handoff (Release-ready audit + initial live GPU cutscene verification on MC 26.3)

- **Live in-world cutscene staging & GPU visual verification (`CutsceneStage.java`, `CutsceneScreen.java`, `Cutscene.java`, `Talks.java`, `HudFrontier.java`, `HaloVisor.java`, `CampaignScreen.java`, `MapBenchmark.java`).**
  - Built `CutsceneStage.java` to stage real in-world Halo 3.5 set-pieces & live actors directly inside the player's generated Minecraft world for every campaign beat: playable *Forward Unto Dawn* aft wreck (lit shroomlight hull + sea-lantern war table + cleared breach trench + Brute patrol), UNSC Pelican dropship LZ (`fob_drop`), Forerunner Survey Spire + 16807 Humble Corner (`spire_meeting`, `cartographer_secret`), Covenant Jamming Relay (`gorvane_relay`), downed Phantom + Arbiter/Sangheili allies (`arbiter_rally`), Brute Scarab Yard (`scarab_yard`), early Nether Portal warning (`nether_early_warn`), breached Forerunner Index Vault with a pre-lit glowing Nether Portal + Flood (`vault_breach`), monumental Citadel Arch + TWO dropping Covenant Scarabs + Captain Gorvane + Arbiter & Sgt. Vance (`citadel_two_scarabs`), and Humble Corner's pre-built, pre-lit 12-frame End Slipspace Gate (`draft_void_gate`, zero Eye of Ender grind).
  - Added `CampaignScreen.java` (`Continue Survival Campaign` / `New Survival Campaign (Random Seed)` / `Back`) behind the `SURVIVAL CAMPAIGN` menu button.
  - Added automatic dialogue-length duration stretching + multi-talk queueing in `Cutscene.java` / `Story.java`, immediate ambient-chatter preemption (`Talks.clearForCutscene()`), and steady zero-velocity camera anchoring.
  - Added `-Drig.cutscene=...` live GPU cutscene test mode to `MapBenchmark.java` and visually inspected all 5 live 1280×720 TITAN X captures (`dawn_orbit`, `fob_drop`, `spire_meeting`, `vault_breach`, `citadel_two_scarabs`). The visual inspection caught and fixed 4 real defects: `HaloVisor.draw()` checking `CameraPreview` instead of `LiveCamera` (now 100% clean cinema frame with zero HUD/crosshair/radar/duplicate-subtitle leak), skip hint overlapping wrapped bottom subtitles (moved cleanly to top-right letterbox bar), `NETHER_PORTAL` popping before its obsidian frame finished placing (two-pass frame-then-light), and exterior camera raycasts clipping inside the *Dawn* roof.
- **Gamepad & CouchCraft polish (`Gamepad.java`, `Pictures.java`, `Hands.java`).**
  - Fixed native `SDLStdinc.SDL_free(ids)` cleanup on `SDL_GetGamepads()`, moved right-stick camera look to per-frame `Gamepad.lookFrame()` via `Pictures.next()` for smooth 60/120/144 Hz aiming, added Right Stick Click weapon scope zoom on foot, `Start` pause menu, and controller skip (`A`/`B`/`Start`) during cutscenes.
- **Still pending external / user-gated steps:**
  1. Importing the 152 VoxCPM2 voice files into `.hks` once the owner generates and hands over the batch.
  2. Physical USB/Bluetooth controller feel test.
  3. Minecraft **26.4** upgrade commit once the owner is ready to move Prism from 26.3 → 26.4.

## Previous handoff (Milestones 2–5 initial build on MC 26.3)

- **Milestone 2 perf & cleanup (`HaloSky.java`, `HudCanvas.java`, `MapBenchmark.java`, `halo3mc.accesswidener`).** Eliminated remaining per-frame `MemoryUtil.memAlloc` uniform churn in `HaloSky` and `HudCanvas`, trimmed 9 dead entries from `halo3mc.accesswidener` down to `RenderPipelines.register`, and added `onInputReceived()` in `MapBenchmark` so MC 26.3's `SHORT_AFK` 30 FPS limiter doesn't skew automated GPU benchmarks.
- **Milestone 3 fast converter & Windows Setup GUI (`converter/h3ek/`, `installer/`, `Rules.java`).**
  - Added `H3EKFolder` direct folder reader + `open_kit()`, bundled Steam `7zr.exe` native LZMA2 extraction in `archive.py`, SciPy `ConvexHull` in `hulls.py` (replacing O(V³)), single-decode cubemap mips + `argpartition` in `mirrors.py`, zlib level 3 in `packed.py`, O(L) light accumulation in `masonry.py`, persistent FSB handle + direct MCC `sfx.fsb` support in `sounds.py`, hoisted `marks.Marks` + uncompressed scratch `.npz` + threaded parts in `journeys.py`, and `--maps`/`--sfx`/`--workers` + `ProcessPoolExecutor` in `library.py`.
  - Built standalone Windows Setup GUI ([setup_gui.py](installer/setup_gui.py), [detect.py](installer/detect.py), [packager.py](installer/packager.py), [build_exe.ps1](installer/build_exe.ps1)) that auto-detects Steam H3EK, all 6 MCC voice banks (`english`, `french`, `german`, `italian`, `mexican`, `spanish`) + `sfx.fsb`, and Prism/Minecraft/Modrinth/CurseForge `mods/` folders, and packages split pack jars or loose assets with zero Python/Java/Gradle needed once bundled with PyInstaller. Updated `Rules.java` missing-assets screen.
- **Milestone 4 "Halo 3.5" Survival Campaign, Live Cutscenes & Dialogue Overhaul (`story/`, `client/story/`, `MainMenu.java`, `HaloCommands.java`, `Frontier.java`).**
  - Added dedicated **`SURVIVAL CAMPAIGN`** button on `MainMenu` (`CampaignWorld.java`) launching isolated random-seed Survival Campaign worlds while leaving `SINGLEPLAYER` pure sandbox.
  - Built data-driven live in-world cutscene engine (`cutscenes.json`, `CutsceneSpec`, `Cutscene`, `LiveCamera`, `CutsceneScreen`) with smooth multi-shot camera splines, wall-clipping raycasts, letterbox bars, title card, subtitles, co-op invulnerability, frozen nearby hostile aggro/Creeper fuses, and `"Hold Space or Esc to skip"`.
  - Built data-driven 4-Act Halo 3.5 Campaign director (`campaign.json`, `Campaign.java`) with zero forced day-timers, Marines gated until after Adeyemi's `radio`, early Nether Portal warning (`nether_early_warn`), Nether Index Raid, FOB Scarab recall (`/halo3 campaign scarab`), **"Two Scarabs!"** Citadel push, and optional Draft Void side op.
  - Overhauled dialogue (`Story`, `Moments`, `Talks`): `Rank.STORY` preempts waiting ambient banter, story voices (`chief`, `cortana`, `adeyemi`, `corner`, `arbiter`, `gorvane`) play at full HUD clarity, strict HUD visibility (`dot > 0.74` + unobstructed LoS, no blind `< 2` block bypass), `death` vs `death_nobed` routed by intact bed/respawn config, `pig`/`cow`/`sheep` split cleanly, and all `part8.txt` MC 26.3/26.4 mob sights wired.
- **Milestone 5 CouchCraft & Overworld Compat (`client/input/Gamepad.java`, `Compat.java`).**
  - Native SDL3 gamepad driver (`Gamepad.java`) with radial deadzone, nonlinear Halo aim curve, subtle hostile aim-assist slowdown, zoom scaling, unfocused-window polling, and full Scarab pilot controls (`LT` or `RS` scope toggle, `Y` or D-pad Up swaps weapons).
  - Reflection-based Iris & Distant Horizons compat guard (`Compat.java`, `MapFogMixin.java`); `HaloSky` stays ON in Overworld worlds per owner preference.
- **Still pending live/external steps:**
  1. Live playtest of cutscenes (`CutsceneScreen` not yet visually inspected in a live client; set-piece structures like the *Dawn* wreck and scripted NPC/Pelican choreography are next layer).
  2. Importing the 152 VoxCPM2 voice files into `.hks` once generated.
  3. Bright outdoor campaign map visual check & uninterrupted moving Vulkan FPS run.
  4. Minecraft **26.4** upgrade commit once the owner is ready to move Prism from 26.3 → 26.4.

## Previous handoff (Milestone 2D/2E & Scarab IK)

- **Mode & Inventory isolation (`Lobby.java`, `Kept.java`, `LobbyGameTest.java`).** Both multiplayer maps (`Arenas.MAPS`) and campaign levels (`Arenas.LEVELS`) now close open containers, snapshot Survival state via `Kept.take()`, clear inventory, set Creative on Look Around (or Survival + fresh mission kit on storied campaign), and restore home inventory/slot/mode cleanly on leave or rejoin. Verified by live GameTest `visitsKeepTheHomeInventory` across both `isolation` and `floodgate`.
- **Overworld markers & AI alertness (`Frontier.java`, `Acts.java`, `Brain.java`, `Field.java`, `Paths.java`, `HaloMobEntity.java`).** Discovered bases/nests stay marked out to `HEAR` until cleared; Supply Drops require arrival (`TAKE` + 12 vertical blocks) before completing; failed `rumour()` chunk checks expire after 60 s instead of caching forever. Stationed guards sweep ±55° around their post bearing; players are prioritized ahead of passive mobs/villagers in perception; walking/sprinting footsteps (not crouching) and moving vehicles emit noise to `Field`; sleeping Grunts wake on close touch/footsteps; Flood `overrunSite` aggro widened from 48 to 96 blocks; `Paths.clearSight()` lets AI see through up to 2 leaf blocks.
- **Scarab traversal, IK flip fix & pilot controls (`HaloLimb.java`, `ScarabPose.java`, `ScarabWalk.java`, `ScarabGround.java`, `ScarabMind.java`, `HaloScarab.java`, `HaloVehicleEntity.java`, `HaloInputHandler.java`, `Halo3Client.java`, `HaloVehicleCameraController.java`).**
  - Fixed the 180° Scarab leg knee-joint flip when climbing high ledges (`HaloLimb` now bends around the rest limb's mechanical hinge axis `hinge × way` instead of projecting `elbow - shoulder` which inverted past hip height; `ScarabPose` damps hip-pivot swing near zero horizontal offset and clamps over-reach ankle tilt to 40°). Verified by new `ScarabPoseTest` across all 4 legs over `-16..+14` blocks and steep hull-over-foot climbs.
  - Fixed `ScarabWalk` climb-height deadlock (`settle()` checks requested `forward`), added 3-lane median `uphill()` probe (`RouteTest`), expanded `ScarabGround.crumples()` (fences, walls, snow, ice, pumpkins/melons, lily pads, giant mushrooms), and fixed water wading under plants/ice.
  - Added pilot **Auto Top-Turret** (default OFF; toggle with `R` while piloting, synced HUD toast, 1.25 s LMB manual override grace) and **Momentary Front-Cannon Zoom** (hold `C` or Middle Click while piloting to glide smoothly onto `primary_trigger` with 1.55× FOV zoom & scaled sensitivity, releasing glides back out).
- **Missing texture fallback & rig walk (`HaloTextures.java`, `BlockMaterials.java`, `HaloModelFeature.java`, `MapMaterials.java`, `MapBenchmark.java`).** Failed textures fall back to neutral grey/transparent (`HaloTextures.missing()`) instead of solid white `standIn()`. Added `-Drig.walk=true` walking phase to `MapBenchmark`.
- **Verification.** 22/22 converter tests passed (`test_check.py` updated for single-repo `private/` rule), 258/258 active unit tests passed (0 failed, 1 Linux-only skip), **161/161** live-server Fabric GameTests passed, `python tools/check.py --all` passed, and live GPU `rigClient` captured a clean Floodgate shot (`floodgate.png`). Note: `rigClient` hit MC 26.3's `SHORT_AFK` 30 FPS throttle after 18 s idle with `vsync=true`; moving route benchmark still needs an uninterrupted run with `inactivityFpsLimit` disabled in `rig/options.txt`.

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

1. **Install & playtest** the fresh code-only `halo3mc.jar` in Prism (Scarab climbing + IK smoothness, wheel/`R` swap and right-click scope, Look-Around inventory isolation, smarter enemy awareness).
2. **Frame pacing.** Run uninterrupted moving route benchmarks on Vulkan & OpenGL (disable `SHORT_AFK` / VSync in `rig/options.txt` for apples-to-apples p50/p95/p99 comparison). Check remaining Milestone 2A/2B allocations & `BlockLook` Overworld pruning.
3. **Milestone 3 (Fast Converter + Setup `.exe`) & Milestone 4 (Halo 3.5 Survival Campaign).** Wait for the user's 152 VoxCPM2 voice files (`private/voxcpm2-batch/Batch to record.csv`) to convert to `.hks` and wire into Survival Campaign.

Known quirk: the patrol test in `FrontierGameTest` ("nobody is left behind") has intermittently flaked in full runs while passing alone (passed in the Dec 28 full run). All campaign levels except The Covenant were only visually checked at one spot each.
