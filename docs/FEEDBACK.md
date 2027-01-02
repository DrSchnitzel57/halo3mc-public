# Playtest Feedback

Everything reported after playtesting, in the owner's words where they matter. Keep what was liked as it is. **Done** means changed and checked in the test rig; whether it feels right waits on playtesting.

## Dec 31

- **"make it possible to use however many players", then "stick to the minecraft limit"**: 8. Everybody spawns as the Chief, as in Halo CE.
- **"`/spawn scarab` or anything … and not fight or argue with me"**: done, on every map and in every world.
- **His Scarab's leg was worn down by small things**: only heavy weapons hurt one of his now, and it mends.
- **Inventory on in Firefight and Battle Royale, a toggle in the others**: done.
- **"actually keep cussing out of our custom lines"**, **"That kind of shouting out time feels a little artificial"**: both hold for everything written from now on.
- **"OK curious, would it work on my m4 macbook pro?"**: the game does, checked on GitHub's Mac. How Halo looks there waits for his.
- **Bots "looked a bit like they were lagging, and that wasn't even a lan game"**: right, and fixed (`Trail`, `Steps`, `HaloAnimClock`; numbers in HANDOFF).
  Waits for his eyes.
- **"Wouldn't a cutscene just need to play on the whole screen when your doing split screen?"**: done. Over the network everybody still sees it by himself.
- **"everything other then humble corner's creations all remains the full halo 3d model right? Including humble corner himself?"**: yes, a rule in PLAN now.
- **"I'd really appreciate you to do live tests on my computer"**: the first thing to do for whoever can reach it.
- **"I want better grappling hook, faster, or progression idk"**: both. It pulls faster and is ready sooner from the start, and gets better with
  1, 3, 5 and 8 bases taken (`Grapple.REELS`). Waits for his verdict; it still must not whip anybody about.

## Dec 28 playtest follow-up

- **Done (verified on live TITAN X rig):** The opening now uses the intact *Forward Unto Dawn* frigate (`trench_frigate`), its hangar deck, and three lift platforms; `dawn_orbit` descends from the sky and chains into `dawn_interior` so Chief wakes on the real solid deck and walks cleanly out of the bay. Keep ship interiors asset-based; reserve visible Minecraft construction for the world and the monitor's work. See [CUTSCENES.md](CUTSCENES.md).
- **Done (verified on live TITAN X rig):** All 16 cutscenes were sampled on the live GPU (including fixing `nether_early_warn` eye-flare framing and `citadel_gorvane_down` terminal orientation). Confirm framing on varied terrain and during co-op.
- **Done (verified on live TITAN X rig):** Scarab pilot controls now treat the **Focus Cannon** and **Top Plasma Turret** as 2 swappable weapons (`Scroll` / `R` / gamepad `Y` or D-Pad Up), `LMB` fires the selected weapon, auto top-turret runs only while the Focus Cannon is selected (never while Top Turret is selected), and `RMB` / `LT` / `RS` toggles a clean **2.2x exterior weapon optic scope** (head-brow optic with dorsal elevation fallback for the cannon; unobstructed 360-degree crown optic for the top turret) with Halo's targeting visor overlay and zero hull clipping. Physical controller feel still needs playtesting.
- **Done:** Restored Halo's steady camera (`GameRendererBobMixin` cancels Minecraft head bob when holding Halo items/vehicles or on Halo maps while keeping Halo weapon walk motion and synced sky projection).
- **Done (Dec 31):** Voice lines with one-word cues: the whole script was written and recorded anew.

### Original report

- **Opening / *Forward Unto Dawn* cutscene & frigate staging:**
  - Chief spawns *outside* the frigate instead of crashing/waking inside it.
  - The frigate renders in late (pop-in) and looks bad where it sits.
  - **All 16 cutscenes** need a thorough end-to-end polish pass (staging, preloading/chunk-loading so models never pop in late, camera angles, transitions, and smooth rendering/playback across all beats).
- **Scarab pilot controls & zoom rework:**
  - Current front-cannon zoom clips into the **inside of the Scarab's nose/hull** and renders the inside of the hull instead of a clean exterior/muzzle sightline!
  - Owner wants a **zoom toggle** (matching how normal Halo gun scopes work — toggle/scope behavior consistent with other weapons).
  - Proposed cleaner **weapon-swap Scarab controls** (evaluate & implement):
    - Treat the **Main Focus Cannon** and **Top Plasma Turret** as **2 swappable weapons** (e.g. scroll wheel / weapon switch) instead of separate LMB/RMB triggers.
    - **Left Click** fires whichever Scarab weapon is currently selected.
    - **Right Click** zooms/scopes whichever weapon is currently selected (both main cannon AND top turret, following normal gun scope behavior and placing the camera cleanly outside the hull with unobstructed sightlines!).
    - **Auto-turret behavior:** When the **Main Cannon** is selected, the **Top Turret** can auto-fire (or auto-target) at enemies; when the **Top Turret** is swapped in manually, auto-turret is **OFF** even when not actively shooting.
- **Voice line generation prompts :**
  - The descriptive speaking methods / stage-direction additives made the VoxCPM2 voice inflections and emotions feel off/unnatural.
  - Next voice-line pass should simplify emotion/style prompts down to **simple one-word cues** (e.g. `question`, `calm`, `excited`, `analytical`) and let the base voice carry the natural delivery.

## Latest engine playtest

- The owner reported significantly better rendering and performance. Occasional hitches still need a longer moving test. Record the map, route and worst frame times.
- **Camera bobbing clarified by owner (Dec 28):** He wanted Halo's weapon walk motion with Halo's steady camera — NOT Minecraft's vanilla camera head bob. Fixed so Minecraft head bob is cancelled on Halo gear/vehicles/maps while sky projection stays synced during hurt shake and vanilla items.
- Guardian had a gray band cutting through nearby walls. The sky-layer fix passed the development client check on OpenGL and Vulkan. Revisit the original location in Prism.
- Prism crashed on Vulkan while logging the GPU name. The owner subsequently reached gameplay on Vulkan after the logger fix.

## What he liked. Leave it alone.

- The menu's music. Weapon skeletons, reload animations, how the assault rifle fires, the sniper, the variety of ranks.
- Enemies' animations and sounds, and legs that go the way they walk.
- The renderer: "PHENOMENAL so much better!!! Textures, lighting, all vastly improved."
- Bullet marks and what each material does when it is hit: "genuinyl impressive".
- The Scarab: "falls down, starts walking, and looks AMAZING!!"
- The size of everything in first person.
- Plain Minecraft with anything but a Halo thing in hand.
- "wow quality is amazing overall."

## What he asked for

| He said | What came of it |
|---|---|
| Feel like Halo 3, not a scrapped-together imitation; "the little thigns really matter" | Everything is read from the game's own files; see `AGENTS.md` |
| Frames drop, even with 30 enemies in sight; the same fidelity at every distance | New renderer on the graphics card. No simpler models for what is far off. The battle bench runs 60 fighters and a Scarab. His own frame rate is not known yet: read `logs/halo3mc-frames.log` after he plays |
| "a bunch of covenant fight some marines and only oculd hear about 1 or 2 sound clips at a time" | Done: Halo's own mixing, with as many voices as Halo allows for each kind |
| Trails looked fake; bullets sideways or in his face; projectiles "like a weird icon" | Done: Halo's own effects for every gun and vehicle |
| No charge on the Spartan Laser; no shoulder camera for heavy guns; sword and hammer static | Done |
| Reloading while zoomed: leave the scope, show the reload, stay out | Done |
| Hands did not line up in some reloads | Done, checked gun by gun |
| Keep sprinting, and keep the gun in sight | Done |
| Vehicles slide like sprites, ride hills badly, Ghost shoots off sideways | Done: Jolt with Halo's own masses, wheels and suspension |
| "Vehicles turn and drift feels too slow"; hard to drive over hills | Done: Halo's own steering; blocks are ridden as slopes. Waits for his verdict |
| Missing vehicles, "esp tanks" | Done: Scorpion, Wraith, Hornet, Gauss Hog, Prowler, Elephant, Shade and the turrets |
| Shield glow and camouflage float beside the body and in front of him when he moves | Done (Dec 31): only with a shader pack, whose shadow drawing handed them a second place. Waits for his look |
| "Elephant machine gun don't worky" | Done (Dec 31): it had no gun at all; a test now fires every gun of every machine |
| With a shader pack the flashlight and many small particles are broken | Open, later: he says Halo's own light on ordinary worlds matters more |
| Scorpion shots landed low and left no smoke | Done |
| Scarab: stood a foot below its deck; wrong landing; legs and core took no shots; walk a bit off; green glow in the wrong place; light flickered | Done |
| Infection forms get stuck in the ground | Done |
| Enemies rush in without a thought; "exactly like Halo" | Done: Halo's own minds, with cover, retreats, squads and speech |
| Voices repeat | Done: every line Halo has, chosen the way it does |
| Grunts too red, Elites too dark | Done |
| More kinds of music, whole songs with quiet between them, not switched by every fight | Done: Halo's own music led by what goes on, with Minecraft's pauses |
| Grenades: wrong throw, too quick, too soon | Done |
| Grenades should break ordinary hard blocks, never bedrock | Done |
| Item pictures poor or missing | Done: pictures of Halo's own models |
| Maps as Halo as can be, "but still a sandbox minecraft world" | Done: Guardian, The Pit, Valhalla, Last Resort out of blocks one can dig |
| Matches with friends and bots: "pvp is sosooocooccolccoccolclllllll" | Done; not yet played with a second person |
| A survival world: Infinite's bases and rescues, Minecraft's own progression, light, easy to start | Done |
| Grappling hook | Done; waits for a round or two of how it feels |
| Creative: "just bornal infinite grenades" | Done; the rapid throwing is gone |
| "Fuel rod cannon all the sudden this time has no bullet or trail" | Done. The converter had left out 197 objects without a word: shots, turrets, wreckage, skies. It says so now, and fails |
| "I have been fyling ffro 10 min and haven't found a single strcuture halo" | Done: a place looks around for even ground instead of giving up; the nearest one he does not know is marked |
| A drop "about ever 2 seconds or so not too bad but very consistent", on the title screen too | Two clocks: Minecraft's own limit of pictures a second next to a 60 Hz screen that waits as well. Where the screen sets the pace the limit is lifted now. Java clearing up was the other half: another collector and 8 GB. Waits for his verdict |
| Shells of the assault rifle float | Done: what an effect does not say is as its template says |
| Hills pull a car "back down over the curve"; drift does not match in fast turns | Done: in the air it keeps the way it left the ground; a slide settles instead of jerking. Waits for his verdict |
| Chief walks up what he only came near | Done: only what he walks straight at, and no crates or vehicles |
| No sword lunge at whoever is in the red reticle | Done: Halo's dash first, then the blow |
| Dies fast in matches, and bots heal almost at once | Done: bots had the Arbiter's body. Everybody is made the same now |
| The chat shows in the lobby; how do friends join without a world | Done: hidden; the lobby is open to his own network, and whoever comes lands in it |
| "I hit a burte in survival normal with a gravity hammer three times before he died"; energy sword too | Done: outside matches everything was reckoned by the table of the Tilt skull. One blow now, two for captains with the sword and for chieftains |
| "Is flood still spawning at night?"; "are their flood outposts yet?" | Done: it comes every night he is out in, early on, and real nests are places in the world, with sacks that burst and hearts to burn |
| The grappling hook lets go too late and "whips you around for a second or two"; its rest is too long | Done: it lets go sooner, the pull settles near the end, and 2.1 seconds instead of 3.5. Infinite has 4 at first and 2 when it is made better |
| Dark squares around bullet marks and blood at night | Done |
| Steps in Sandbox's sand and other maps' beaches stood out dark | Done: they lie in the light of the dune |
| All multiplayer maps and all campaign levels, "but still a sandbox minecraft world" | All 24 maps are made; The Covenant as a world and with its story. The other levels come after the new features |
| A view over the shoulder; drive a Scarab | Done: once its crew is gone the screens can be taken; its head burns where he aims, and he turns with it. In creative an empty one can be called down |
| Chief and Cortana talk about the square world; voices he makes himself | Done: 1,148 lines, all with his recordings (Dec 31). `converter/h3ek/recorded.py` takes his files. No voices are copied from the actors |
| Mobs without a line of their own (blaze, witch, slime, pillagers and so on), Flood that takes villagers, Minecraft's monsters picking fights with Halo's soldiers | Backlog: he wants all of it in the end, nothing of it is begun until he says so |
| The hook "still hadn't released you and stopped your momentum short"; its range must stay | Done: it lets go by itself on arrival and he keeps his speed, over a cliff's edge too. The range is what it was |
| "Should we make arbiter the other people who join?" | Done: the host is the Chief, whoever joins is the Arbiter. Elites are friends out there |
| More modes | Done: Assault, Territories, Juggernaut and VIP by Halo's own rules; SWAT, Team Snipers, Big Team Slayer, Fiesta and Big Team Flags as presets |
| The Scarab he drives: its top gun kept aiming by itself, left click for that and right click for the big one | Done; it points as far down as he aims, and is drawn where it really shoots |
| The Scarab stopped at steep ground and deep water | Done: its legs reach further and are drawn out, it raises itself before a cliff, wades over any depth, and stands taller or lower on Space and Shift |
| Lights shine over blocks that should hide them (Hornet, the Scarab's gun, sun on water) | Glares: done, they are dimmed by as much of the light as is hidden, machines included. Water: being looked at |
| Hunger Games instead of battle royale? | Asked him whether to add it as a second way to begin, after battle royale |
| Any mode in a random Minecraft world | Done: land of a kind he picks, never seen before; bases, guns, vehicles and marks lay themselves out on it |
| Maps built in Minecraft himself, played like the others | Done: marks and vehicles out of the Forge, a name, a size, saved from the mark in the middle; they lie under My maps. Grifball's court is one of these |
| Battle royale: empty hands, a ring, pods, vehicles, supply drops, squads, enemy bases that can be turned off, bringing friends back, about 20 minutes, 50 and then 100 | Done: 16 to 19 minutes in tests with bots; a map of the land in the corner and on Tab |
| A Gravemind | Asked about, not decided |
| Sharing the code so that others can convert their own files | Done: he published it as halo3mc-public on Dec 27; the work goes on there |
| Dies or starts something new and lands in what he did before; "the whole mechanism should be changed" | Done in 21: `Lobby.home` ends whatever somebody is doing before anything new begins; the world for matches always opens in the lobby (`ArrivalMixin`); Start never joins a match he only left; nobody in a match dies Minecraft's way; "Resume solo game" never means the world for matches |
| The one with the gravity hammer is invincible again and again | Done in 21: at crash sites everybody was kept unhurt while the player was more than 56 blocks away; now only until he has once been near or hits them |
| Brute shields come back too fast | 25 s then 6 s is Halo's own. A bodyguard's regenerator filled them in under 2 s, under fire too: now 8 s, and only one regenerator at a place |
| The black door "teleports you to the top of the ship"; the dirt tunnel was closed off | Done: a wide, straight tunnel with the real land at its end; doors stay shut until the story needs them |
| Cores way too big; floats on top of the ship; the door up there is not attached to anything | Done: cores as tall as he is; the hull is solid where one sees it; the door and the antenna are on it |
| Adeyemi answers the moment the cell is in; her surprise lasts ".1 seconds"; Chief says his number twice; "why she is there and how surprised she is to see you just all not right" | Done: Cortana gets the antenna going first; Adeyemi does not believe it, says what sent her, and stops before him when she lands. New lines, words on the visor until he records them |
| "He's fine, he's fine"; Cortana in Humble Corner's voice for a line | The first is cut; the second is a stopgap until he records it again |
| Cortana's skin and everybody's mouths stand still in the films; they jolt at cuts | Done: her circuits flow, mouths move, and what a film draws is ready before it begins |
| The ring's land turned faster than its blocks; a film had other Halo music under it; the tube's film ran backwards | Done |
| Enemies see through walls; E both picks up and opens the bag; the mouse did not choose in long lists | Done: things set down block sight; E opens the bag and guns on the ground ask only when it is full; lists follow the mouse |
