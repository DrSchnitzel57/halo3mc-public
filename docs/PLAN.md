# Plan: polish, the crash, and a real campaign

December 30, 2026. Replaces the five-milestone roadmap, which is in git history at `9e8b7fb3`. It comes from a read of the whole
code at that commit and from the owner's answers. **Contains story spoilers.**

Work goes in the order below. Nothing is done until it has been watched or played, not just built.

## What the owner decided

| Topic | Decision |
|---|---|
| Order | (Jan 1) All cutscenes flow without a load or a hitch; then all ten missions are played from start to finish on 26.4.1; then people act by themselves in play; then the old list of bugs |
| Order now | (Jan 2) The list of bugs from his playtest first; then **one mission perfect**, from waking up to the end of First Foothold, until he says it feels like Halo; then the others, one at a time. Later that day: all of them to perfection, without coming back to him before he writes |
| How scenes move | (Jan 2) He does not act them himself, and no made-up video. Small moves out of his own Halo 3 files (a stand, a turn, a point, a nod) joined by our code; never a whole Halo 3 moment. All thirty scenes stay |
| No village to save | (Jan 2) Mission 2 has no villagers. He comes to a Pelican that was shot down, with wounded around it, and the gun that did it |
| The dirt wall | (Jan 2) Whoever wants to builds one. Nothing waits for it, and nobody asks for it |
| The portal in mission 7 | (Jan 2) He takes the Scarab, drives it there and burns it shut himself. Vance, the Arbiter and the others hold the gate together meanwhile; she is gone when he is back |
| The Flood's first night | (Jan 2) It comes for his own base, not for somebody's village |
| Gorvane | (Jan 2) He believes in the Journey, he is angry, and he wants to prove that he is worth it. All three |
| Brutes | (Jan 2) As in Halo 3, to the number. What felt wrong was who stood there: five bodyguards and a chieftain at the first gun |
| Nobody knows by magic | (Jan 2) Whoever knows something has seen, heard or been told it |
| New lines | (Jan 2) One batch of recordings at the end, words on the visor until then |
| More of Halo | (Jan 2) Fights built the way Bungie builds them, talk in battle, things to find |
| Opening | Halo 3's own ending first, then "Seven months later" and our story. Each film can be skipped for itself. Watch, then walk through the falling ship, then the impact |
| The wreck | The real rear half of the *Dawn*, full size, with a crash scar. A starting point to explore and loot, not a home base |
| Cutscenes | (Jan 1) Halo 3's ending stays as it is. All the others are ours: nothing of Halo's scenes is used in them, because "if it's recognizable as an iconic scene I just think it looks weird". They stay proper cutscenes. The camera is steady, as Halo's is, and people move with the weight and at the pace Halo's do |
| Acting in play | (Jan 1) What moves people in cutscenes is to move them in play as well: Marines at bases, partners in missions, enemies before a fight, teams before and after a match |
| Far land | (Jan 1) None of our own, "its not minecraft". Whoever wants to see farther has Distant Horizons |
| Shader packs | (Jan 1) Halo's own look comes first; packs stay possible |
| Who it is for | (Jan 1) First whoever sits on his couch and friends online, then everybody. No release before he says so |
| Seeds | Everything has to work on any newly generated world |
| Structure | Open world like Halo Infinite, about as long as a full Halo campaign (8 to 10 hours) |
| Tone | Serious Halo with dry humor. The square-world premise and the Minecraft jokes stay |
| Story | Needs a full plot, better lore for the Covenant and Flood, and characters that sound like themselves |
| Crossover | Mobs join the war, the Flood infects them, Minecraft places matter to the story, building helps in missions. Mobs exist because the Monitor's work is full of mistakes |
| Voices | All 1,148 lines of the new script, `tools/story`, were recorded on Dec 31. Lines changed since are words on the visor until he has recorded them; `tools/story/to_record.txt` names them |
| New worlds | The campaign is on by default in survival and creative |
| Scripts | A draft for each act, approved by the owner before anything is built |
| Split screen | One game, one window, no second account, the way Couchcraft does it |
| Before showing it widely | Installer, controller, split screen and online co-op all have to work |
| Name | "Halo 3.5, a Minecraft mod". Files and folders stay `halo3mc` |
| Look against speed | Looks first, but never under 60. Nothing may visibly go missing in a big fight |
| How a Spartan lives | Shield and Halo's body everywhere, no hearts, no hunger, with a switch. Food does nothing and can still be eaten |
| Language | No cussing in our own lines. Halo's own recordings stay as they are |
| His biggest wish | "Everything work smoothly and look right and feel right", a story that is paced right, in any random world, and he can place and call whatever he likes, in creative and with commands in survival |

## What the audit found

**Opening**
- The frigate is about 490 blocks long and travels 172 blocks at 7 to 10 blocks a second, without turning, then stops at once.
- `CutsceneSpec` has no tracks for effects, sounds, shake or light, so there is no fire, impact or scar.
- The model is a whole frigate, but the dialogue describes a broken one. `LandingBay` checks 110 x 45 blocks of a ship 155 wide.
- Chief is never shown. The jammed hatch, armory and Phantom in the dialogue do not exist.

**All cutscenes**
- One or two slow moves each. `playbackSeconds()` stretches them to fit the dialogue, up to 4.6 times. Nothing is cut to a line.
- `control_room_end` plays all four talks of `end`, so the Monitor is both talked down and beaten.
- Sets are built where the player stands. `clearPad`, `buildBreachedVault` and `buildEndSlipspaceGate` replace blocks without checking for
  player builds.

**Campaign**
- `Campaign.tick` completes every overworld step within 28 blocks of its marker. No objective is checked. The whole route is about 2,300 blocks.
- Markers use fixed bearings and distances from spawn in every world, so they can land in an ocean.
- The older finale (`Finale`, `Citadel`: a searched-for site, a built citadel, Halo's control room) is switched off while the campaign is on.

**Tools**
- `setup_gui.py` never calls `multiprocessing.freeze_support()`, so the packaged exe would open copies of itself. Converter output does not
  reach its window. The README links to a release that does not exist.
- `splitscreen.ps1` passes its settings to Gradle, which does not hand them to the game. Both windows share one folder, and the second
  player has no real account.
- `Gamepad` ignores every screen, and movement is on or off.
- The "60 FPS" results were taken at 720p, standing at spawn with no fight, and look capped at 60.

**What Halo 3 already has** (in the editing kit, mostly not converted yet)
- `frigate_destroyed_back`: the real rear half, 277 x 155 x 139 blocks. It has no collision of its own.
- `130lc_epilogue`: the drifting wreck and cryo scenes, with a camera for every frame and Chief's and Cortana's animations. `cryotube`,
  the epilogue level's rooms, the debris and the foley are there as well.
- `130lb_earth`: `frigate_atmosphere_reentry` fire and trails, and the splashdown of the front half.
- 66 cinematics in all, in one format that lists cameras, actors, effects, sounds and lights by frame.

---

## Phase 1: Fix what is broken

1. **Installer.** Add `freeze_support`, real progress, a disk space check, resume after a failure and cleanup. Build the exe on GitHub and
   run a self-test of it there on Windows. Take the dead download link out of the README until there is a release.
2. **Controller.** Every menu, the inventory and the lobby. Walking speed follows the stick. Weapon swap in two-gun mode, rumble, button
   prompts and remapping.
3. **Split screen.** With [Couchcraft](https://github.com/JCruzGhy/Couchcraft) (MIT, credited) installed beside the mod: one window, up to four
   players, no second account. It has the panes, profiles and controllers already. Ours is to keep everybody's guns, visor, seat and view apart.
4. **Online co-op.** Two real clients through a whole mission: joining late, dying, leaving, coming back, and shared progress.
5. **Safe worlds.** Scenes never replace blocks a player placed. The double ending goes.
6. **Honest measurements.** Benchmarks that walk and fight, uncapped, at 1080p and 4K, on Guardian, Valhalla, Floodgate and The Covenant.
7. **What he decided on December 31 besides the story.** Halo's health with a switch (done). `/spawn` with anything, anywhere, that never refuses (done). His own
   Scarab is hurt by heavy weapons only, mends by itself and at a base at once (done). Firefight and Battle Royale begin with the whole inventory, a toggle
   in the others (done). Quiet Halo music while exploring, more in fights (was there already, `sound/Score`). A short hint the first time a button is needed
   (done, `hud/Hints`). Smarter bots, the medals and announcer lines that are still missing, a simpler lobby.
8. **Servers.** World opened to friends and dedicated server. Everybody brings a copy of the mod made from his own files. Whoever has another version of the mod or lacks
   a map is told so in plain words. A big fight has to stay playable over the internet. A short guide for whoever sets a server up.
9. **Mac.** His second laptop is one. The real game plays on GitHub's Mac in `mac.yml`, without Halo's files; how Halo's models look there is still to be seen.

**Done when** each of these has been used by a person from start to finish, on a machine that is not set up for development.

## Phase 2: The cutscene engine

One timeline with tracks, for Halo's scenes and for ours:

- Camera: splines, handheld, or Halo's own frames, with hard cuts
- Actors: any model with any Halo animation, on marks, looking at each other
- Ships and props: paths with turning and real acceleration
- Effects, sounds, music, camera shake, light, exposure and fades
- Dialogue by cue. Shots wait for lines. Time is never stretched
- World events: blocks breaking, fires, craters
- Hand-over: any moment can give the player control and take it back without a visible jump

With it:

- **Converter step** for `.cinematic_scene` and its animation graphs, as a small extra pack, so nobody converts everything again.
- **Preview**: scrub, jump to a line, and a film strip of every second, so scenes are looked at in full.
- **Site finder** for every mission: searches the seed for ground that fits, keeps away from water and player builds, and builds the place
  before anybody can see it. Tested on at least 20 seeds.

**Done when** Halo 3's own "wake me" scene plays in the game and looks like the original.

## Phase 3: The crash

1. The rear half of the *Dawn* drifts among its debris. Halo's own shot.
2. Cryo. Cortana wakes Chief. Something is pulling on the ship.
3. The ring fills the view. Its edges are wrong.
4. **You play.** A short run through the shaking ship: lights fail, things slide, there is a rifle on the rack.
5. Outside: re-entry fire, pieces tearing off, the ground coming up fast.
6. Impact. The ship plows a long trench through forest and hills. Black.
7. **You play.** Wake in the wreck, search it, climb out through the torn hull, and see the blocky world for the first time.
8. A real Phantom, and the first fight.

The scar is made only in a new world, before the player sees it. A campaign switched on in an existing world picks land nobody has built on.

**Decided with the owner on December 31**, in six rounds of questions:

- Halo's own ship at full size, leaning about 20 degrees. It stays for good, as a landmark and as a base that looks and sounds like Halo. It cannot be broken and is never attacked.
- Halo's real rooms, without a break if they fit into the hull, and else behind a door with a short fade.
- Waking up is seen from outside first, then through his eyes.
- The run cannot be dawdled through: 40 seconds from the locker to the tube. There is no clock and nobody counts down; the ground in the torn hull, the wind and the
  metal tell him. Too slow: the impact, a white flash, and again from the locker. Tilting and shaking are heavy, not sickening.
- With friends everybody runs, and everybody has to make it.
- The campaign and cutscene switches decide whether the opening plays. With both on it plays in full in every new world.
- He leaves with the rifle and whatever he has found. The first fight is small (about 2 Brutes and 6 Grunts on Heroic), and nobody notices him until he acts.
- Any land but the sea, in the morning. A trench of about 300 blocks that stays. No longer loading: the land gets ready while the first scenes play, and the screen stays black
  a little longer if it has to. Then 20 quiet seconds, and the Phantom. Night comes when Minecraft says so.
- Thin black bars, Halo 3's own music. Picture strips of every scene go to him before he plays it.
- It begins after the online test and the measurements of Phase 1.

**Checked in Halo's files on December 31.** All of it is in the Editing Kit:

- *The wreck is the frigate.* `frigate_destroyed_back` moved by 35.25, 89.5 and 0 blocks lies on the rear half of `frigate/frigate` (half of its surface within 0.15 blocks; what
  differs is the torn end). So the frigate's own collision, cut off 26 blocks before its middle, is the wreck's.
- *The rooms fit.* They are the second structure of `130_epilogue` (`_space`): a corridor 5 blocks wide in an L, 57 and 28 long, and a cryo room of 30 by 20 by 7. All of it is 89 by 36
  by 8 blocks, and the middle of the hull is 110 by 56 by 40 there. `cin_flag_corridor` is where its scenes begin.
- *He can get up.* `chief_010la08_3` of `010la_jungle_intro`: lying, sitting up, standing, 17 seconds. In and out of the cryo tube: `130lc03_cin_chief_7` and `130lc04_cin_chief_2`, backwards.
- *A `.cinematic_scene` holds everything*: for every shot the camera of each frame at 30 a second (place, way, up, field of view, depth of field), objects with their animation graphs
  (an animation is called identifier, underscore, number of the shot), lines and music by frame, effects by marker, lights by subject, and scripts. Places count from the scene's flag.

**Built on January 1**, as a first version: the film up to the ring, the run through the falling ship, the wreck with its trench on any land, waking in it, the way out
through the dirt, and the Phantom with the first fight. A new campaign begins with it. Since then: Halo 3's own ending before it, a hall with the reactors under the rooms, a
way up to the top of the hull, the power cell and the antenna, and guns to find on the way. So the first mission can be played from its beginning to Commander Adeyemi's call.
Still to come: waking up seen from outside, smoke and fire looked at closely, and music after the crash.

**Done when** the owner has played it on five seeds and calls it good. It is the bar for everything after it.

## Phase 4: The story

A short script for each act, read by the owner before anything is built. Lines are written to what is on screen. New recordings use
one-word cues.

### Draft lore, not approved yet

- **The ring.** 16807 Humble Corner was left alone to finish it. His fine tools broke, so he placed everything in one-meter units. He
  sent out a beacon because he wanted visitors. That is what pulled the *Dawn* in.
- **What is square and what is not.** Only what Humble Corner made is Minecraft: the land, the animals, the villagers, the mobs and his
  buildings. Everything that came from outside keeps its full Halo 3 model, and so does he himself. (Owner's rule.)
- **Mobs.** He rebuilt life from damaged records and made mistakes. The creeper is a pig with two numbers swapped. Villagers are his best
  attempt at people. Endermen are old builders that still move units about. Zombies and skeletons are repairs that run when the lights go
  out. He is proud of all of them.
- **Places.** Strongholds are his maintenance stations. The End is his first draft. The Nether is where he locked up the Flood, though he
  calls it an unfinished utility level. Obsidian portals are its doors, and ruined portals are locks that failed.
- **Gorvane.** An exiled Brute who found a Sacred Ring and means to light it, start the Great Journey and be taken back. He does not know what
  the rings do. He calls the Index the Sacred Icon and Humble Corner an Oracle, and he means both. (Owner's idea.)
- **Whom he needs.** At first he does not know that only a human can light a ring. Humble Corner tells him, glad to be asked. From then on he
  takes Marines alive, and in the end he comes for Chief. (Approved.)
- **What he is like.** Calm, and frightening. The owner wants him scary. His own Brutes stay out of his reach.
- **His twist.** He believes the Covenant still stands. His brother told him it was gone, and he killed him for it (draft). He sees proof during the
  story, and has to choose.
- **Why he takes many humans.** Everything the Forerunners built opens for a human hand, not only the ring itself.
- **The ending.** Gorvane dies holding back the Flood. Chief talks Humble Corner out of squaring everything else. (Approved.)
- **The Flood.** Gorvane's Brutes break into the Nether to look for the Icon, and the Flood comes out behind them. It learns from what it
  infects: animals and villagers first, then monsters, then Brutes.
- **How it ends.** The Index is the key to a ring's most critical systems, not only to firing it, which fits Halo's own lore. Here it does whatever the one at the controls tells it: light the ring, start on Earth, or close all forty-one portals at
  once. Only a human can place it. Gorvane asks what the ring does, the one question he never asked, and holds the bridge. Closing the portals buries
  the control room, so Humble Corner gives up Earth for good. One portal was counted twice, which is why the world still has Flood in it afterwards.
- **What is at stake.** He sees nothing wrong with squaring everything. He has to be talked round by somebody he has come to care about.

### Characters

- **Chief:** few words, no quips for their own sake. He is funny because he does not try to be.
- **Cortana:** quick and warm, and still marked by High Charity. She works things out from what she sees.
- **Humble Corner:** proud, lonely and precise. Never knowingly funny.
- **Adeyemi:** a tired officer who is good at her job. **Gorvane:** dangerous first. **The Elites:** formal, with dry respect.

## Phase 5: The campaign

Regions with bases, targets and side fights, as in Halo Infinite, and main missions of 40 to 60 minutes. A step ends when the thing has been
done: enemies beaten, device used, object carried, vehicle taken. It all works in co-op.

**The rules** (owner, December 31):

- A mission is a list of goals in the ordinary world, one after the other, with a mark on the visor, a short spoken line and a line of text. Missions come in order, 1 to 10,
  about 1,000 blocks apart.
- He can leave at any moment and come back whenever he likes. A goal that is done stays done. Only cutscenes and a fight that has begun hold on to him.
- Progress belongs to the world, not to a player. Missions are not played again; that is what a new world is for.
- Whoever dies gets Minecraft's own death screen and wakes up at the nearest base or in his bed, whichever is nearer, with everything he had. (Done.)
- What the Forerunners built is Halo's own models. What Humble Corner built is blocks. Blocks always break; Halo's pieces never do, unless they do in Halo 3.
- The tower and the citadel are Halo's pieces with rough steps of blocks. The workshop is blocks at the top, older the deeper, and purely Forerunner at the bottom.
- The Flood is a large part of every night. It never spreads over the world or ruins anything, is gone at sunrise, and its nests do not grow.
- What each mission feels like: 1 a power cell carried from the reactor to the antenna. 2 Cortana calls where each wave comes from, with a mark. 3 the tour has three
  stops. 4 the Marines he saves say thanks. 5 the Scarab is pure power, and the catch at the cliff is a cutscene from start to end. 6 Humble Corner fusses. 7 the corridor
  is slow and nothing attacks in it. 8 Vance at the gate, Adeyemi for the Pelicans. 9 Brutes who gave up speak warily. 10 the Flood calls him "Demon" too.
- Nobody ever mentions that there is a second Chief.

**Who plays whom.** Everybody is the Chief, online and on the couch, as in the first Halo, and does the same mission in the same place. (Owner, December 31.)
The Arbiter is always a character, never a player: the story needs him to be lost until mission 4 and to leave with the Scarab in mission 8. Cutscenes
play for everybody and show one Chief. A world opened to friends takes as many as Minecraft lets in, which is 8.

**The sandbox stays.** Missions happen in the ordinary world, at places on the map, whenever he likes. He can walk away from one in the middle and finds the goals he
had reached. Only the cutscenes, the crash and short stretches such as the way out of the control room hold on to him. Nothing he built is touched. The
campaign can be left off when a world is made; then a short beginning says who is on the radio and whose ring it is, and the talk of the open world plays as ever.

**What the script needs from the game** (`tools/story`, every scene says when it plays):

- Before mission 4 no Elites are about, and before mission 7 no Flood, no Flood nests and nobody who speaks of them. (Done for the old campaign's steps.)
- With the campaign on, only the real Vance and Dunn say their lines, at his base and while the story has them there. Everybody else has Halo's own voices and Ruiz.
- The Nether can be entered early and is only Minecraft's own. The wall that keeps the Flood in breaks at the end of mission 6. The old lock on portals goes.
- Vance and Dunn come to the base by themselves if he goes around them. What he built for the defense is counted: mostly dirt, something else, or nothing.
- Whether he has ever driven a Scarab, and whether he was in the Nether before, is remembered.
- Mission 7 goes straight on into 8. Dusk and sunrise in scenes set the world's clock. No line says how many days have passed.
- The last scene needs a wall at his base, whatever has become of the first one.

| # | Mission | What it is |
|---|---|---|
| 1 | Wake Me | The crash, the wreck, the first fight |
| 2 | First Foothold | Take a base, hold it, Marines land |
| 3 | The Builder | The spire, Humble Corner, and why everything is square |
| 4 | Broken Static | Knock out the relay, then save the Arbiter at a village under attack |
| 5 | Heavy Metal | Steal a Scarab |
| 6 | The Unveiling | The stronghold, the empty vault, the way down |
| 7 | Under the Floor | The Nether, the Index, the Flood |
| 8 | Outbreak | Hold the gate of his own base as the Flood comes, then burn the portal shut with the Scarab |
| 9 | Two Scarabs | The assault on the citadel |
| 10 | The Control Room | Halo's own control room and the ending |
| Extra | The First Draft | The End |

About seven directed cutscenes: the crash, the Marines' landing, Humble Corner, the Arbiter, the empty vault, the two Scarabs, the ending.
Everything else happens while you play. The older citadel and control room come back for the last two missions.

## Phase 6: Look, speed and release

- **Our own look for normal worlds.** Halo's sun, shadows, fog and bloom, built in, with no shader pack needed, and with a switch ("yes halo's light!!!").
  Sky and haze are there already.
- **Any shader pack still works.** Halo models are drawn after the pack is finished, with our own light. That is the likely reason lighting
  feels off. They should take the pack's sun, shadow and exposure where it allows that.
- **Speed.** Fewer things drawn on the big campaign levels, checked with the Phase 1 benchmarks before and after every change.
- **Release** only when the owner says so, with the code jar and the installer and never a jar with Halo's files.

### Scripts

| Act | State |
|---|---|
| 1: Wake Me, First Foothold | Approved on December 31: "This is so much better". His two changes are in. Adeyemi comes down in person, Cortana says "John" once, the amount of joking is right |
| 2: The Builder, Broken Static, Heavy Metal | Approved on December 31, with his notes in it. Gorvane is scary enough. Dunn lives: Chief catches him. The Marines ride out on the Scarab |
| 3: The Unveiling, Under the Floor, Outbreak | Approved on December 31, after two rounds. Vance's death is new, most of the jokes are back |
| 4: Two Scarabs, The Control Room, the epilogue, The First Draft | "Looks good" on December 31. His questions are answered in it: the Brutes' own ship was pulled down too, and it is said plainly that the voice is the Flood's |

They are Claude docs called "Halo 3.5 Act 1 script" and so on. They replace the older lines for the same moments in
`tools/story`, once he has approved them. Lines do not explain what anybody who played Halo 3 knows, and nobody is surprised by it.
The tone is Halo 3's: people under pressure say what the job needs. A joke comes from who somebody is. The owner likes the jokes: a round that cut too
many of them was mostly taken back. What felt like a Marvel movie to him was cleverness in the middle of a death.

## Still open

1. The rest of the draft lore above: told to the owner on December 30, and he had nothing against it. Each act's script is still his to approve.
2. No Gravemind is the working assumption, only a Flood that grows. In Act 4 it speaks once, to Gorvane, in his brother's voice. He read that and it looked good to him.
