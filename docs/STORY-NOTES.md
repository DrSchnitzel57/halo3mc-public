# Halo 3.5 Survival Campaign — Story & Flow Bible

Full creative direction and campaign flow agreed with the project owner. Keep the dry, authentic Bungie-era Halo tone, character accuracy, and deadpan humor — original and grounded, never generic or quippy.

The owner co-writes and approves **each scene individually** before any new dialogue is locked or sent to the VoxCPM2 recording sheet (`tools/story/sheet.py`). Existing recorded lines in `fabric/src/main/resources/halo3mc/story.json` (`tools/story/part1.txt`) are our starting voice; keep what lands and refine or expand where needed.

---

## Cast

- **Master Chief:** Laconic, calm, 1–4 word deadpan answers.
- **Cortana:** Sharp, observant, protective, dryly horrified by Minecraft physics. **She has her own power** — if she needs access to a ship system, establish what she connects to, never a power-restoration fetch errand.
- **16807 Humble Corner:** Lonely, vain, obsessive 100,000-year-old architect Monitor whose fine tools broke in the first century, so he built a whole Halo out of 1-meter "units" by hand. Genuinely proud of his work and earnestly thinks "squaring" the universe is a favor.
- **Commander Adeyemi (*UNSC Level Best*):** Grounded, unflappable UNSC officer trying to coordinate scattered Marines across "graph paper" terrain. Supported by Marines (`Private Dunn`, `Sergeant Vance`, `Corporal Ruiz`).
- **Captain Gorvane:** Stranded Brute Chieftain seizing Forerunner relay spires, convinced the blocky ring is a Sacred Forge of the Gods. Supported by Grunts (`Yaptik`, `Flup`).
- **The Arbiter & Sangheili:** **The Arbiter**, **Commander Orna 'Rethan**, and **Kesh 'Varo** — dignified, dry, and deeply offended by the ring's geometry.

---

## World Mode & Open-World Structure (Halo Infinite Hybrid)

- **Dedicated World Mode:** Launched via a **"Survival Campaign"** button on the Halo main menu, creating and managing fresh random-seed Minecraft worlds wired specifically for the campaign. Ordinary **"Singleplayer"** Minecraft worlds remain pure vanilla sandbox with optional Halo items/encounters and **no forced story**.
- **Zero random day-timers:** Never interrupt the player with timed Monitor visits while they are building or mining.
- **Always-open sandbox:** Covenant FOBs, AA batteries, Marine rescues, Flood Nests, High-Value Brute Targets, mining, and building are freely playable in any order at any time.
- **Player-initiated Story Operations:** Major story beats and live in-world cutscenes sit at marked world landmarks (*Dawn* War-Table, Forerunner Spires, Distress Beacons, Citadel) that **the player chooses when to activate**.
- **Open-world payoff:** Clearing optional FOBs, AA batteries, rescues, and Flood Nests strengthens Adeyemi's orbital Marine/vehicle drops and Sangheili reinforcements, and visibly weakens Gorvane's fortifications at the Citadel.
- **Optional Minecraft crossover (zero grind):** Fighting alone earns every Halo goal; mining and crafting remain 100% optional bonuses. The Nether and End tie directly into Humble Corner's lore without requiring tedious Minecraft grinding — the Nether Breach Gate is already lit by Gorvane's Brutes (Lead B), and the End's "Draft Void" has a pre-built Forerunner Slipspace Gate (Optional Side Operation). If the player also builds their own Nether Portal early, Humble Corner still panics about an *"unapproved geometry breach."*

---

## Full 4-Act Campaign Flow & Live Cutscenes

### Act 1 — Crash & First Contact
1. **Cutscene 1 — Orbital Descent (live/directed, skippable):**
   - Picks up directly after Halo 3. Chief is in cryo aboard the severed rear half of the *Forward Unto Dawn* (lore-accurate: Chief & Cortana alone, since the front half made it back to Earth with the Arbiter).
   - Cortana wakes Chief and warns him they're going in hot toward a Halo ring that looks **completely normal from orbit**.
   - Show the fiery descent → **cut to black on impact** → groaning metal and Cortana calling Chief awake.
2. **Playable *Forward Unto Dawn* Wreck Interior:**
   - Control returns inside a large, working *Dawn* wreck generated in the world (remains permanently as a usable home base to salvage, build around, and use as a war-table hub).
   - Gear is ready in the armory so Chief can leave equipped to fight immediately. Dialogue nudges him outside to investigate.
3. **Cutscene 2 — The Hatch Reveal:**
   - Triggers when Chief forces the jammed airlock hatch open (or steps out any hull breach).
   - Sunlight floods in; camera sweeps out past Chief over the player's **actual generated Minecraft terrain** — giving their first reaction to the blocky world real room to land (exact dialogue to be co-written; revisit `"Just look down"`).
4. **First Expedition & Foothold:**
   - A Covenant Phantom sweeps overhead + a UNSC distress signal draws Chief out onto his first fight.
   - **Commander Adeyemi (*UNSC Level Best*)** hails on radio (`radio`), marking the nearest enemy outpost.
   - Capturing the first Covenant FOB (`firstbase`) brings in Marine/supply drops and marks the Forerunner Survey Spire.

### Act 2 — "Units, Not Blocks" & Three Parallel Open-World Leads
5. **Cutscene 3 — Meeting 16807 Humble Corner (at the Survey Spire):**
   - Player activates the Spire beacon when ready. Humble Corner bursts in with orbiting Sentinels (`monitor` — *"Units, not blocks... two hundred quadrillion of them, by hand!"*), eagerly showing off his consistent trees, mountains, and six-sided cows (`tour`).
6. **Three Parallel Open-World Leads (playable in ANY order):**
   - **Lead A — Captain Gorvane's Brute Fleet:** Stranded Brutes are seizing Forerunner relay spires thinking the blocky ring is a divine forge. Assaulting Gorvane's relay stronghold disables the Citadel's shield/AA network.
   - **Lead B — The Containment Basement (Playable Nether Flood Mission — zero mining grind):** On this blocky Halo, **the Nether is Humble Corner's hastily sealed, overheated "Containment Basement"** where he hid the Flood behind an obsidian gate. Gorvane's Brutes stumble across an oversized obsidian Forerunner Breach Gate (ruined Nether Portal), light it thinking it's a sacred forge, and unleash Flood into the Overworld! Investigating triggers a **live Flood Outbreak cutscene** (Humble Corner panicking: *"They opened the basement!!"* — horrified by non-orthogonal Flood ruining his symmetry). Chief steps straight through the already-lit Breach Gate into a Flood-overrun Forerunner containment outpost inside the Nether, takes down the Flood Biomass Core / shuts down the containment breach from the inside, and fights back out to the Overworld as Humble Corner slams the seal shut.
   - **Lead C — The Slipspace Anomaly (Sangheili Arrival):** Tracking a faint slipspace tear brings a Sangheili Phantom punching through the sky searching for Chief — carrying **Commander Orna 'Rethan**, **Kesh 'Varo**, and **The Arbiter** in solo (in co-op where Player 2 is already the Arbiter, the Phantom brings Orna's Elite strike team instead of duplicating the Arbiter). Triggers a deadpan Sangheili arrival cutscene and unlocks allied Elite squads for FOBs and the Citadel assault.

### Act 3 — "The Unveiling" (Twist) & Optional Side Operation ("The Draft Void")
7. **Cutscene 4 — The Secret (at the Cartographer / Spire Overlook):**
   - Once the player advances the leads and activates the Overlook beacon, Humble Corner cheerfully explains his grand "Unveiling" (`secret`): firing the ring won't wipe out life — it will **"square" the entire universe into 1-meter cubes** (*"Everybody is round until they are not."* / Adeyemi: *"I'm going to need that in writing."*).
8. **Optional Epic Side Operation — "The Draft Void" (The End — zero Eye-of-Ender grind):**
   - Unlocked in Act 3 / post-game without blocking the main Citadel finale. Adeyemi or Humble Corner marks a **pre-built Forerunner Slipspace Gate** (End Portal) to Humble Corner's *"Early Drafts / Prototype Void"* where he tossed his first failed geometry experiments (*"The dragon was supposed to be a Banshee, Reclaimer — my fine tools were already failing!"*). Bring your Halo weapons, grappling hook, and allies straight in to take down the Ender Dragon for hilarious dialogue and a unique reward/artifact.

### Act 4 — Combined-Arms Citadel Assault, Control Room Climax & Post-Game
8. **Cutscene 5 — Citadel Assault & Scarab Orbital Drop:**
   - Approaching the Citadel triggers a live combined-arms push: Adeyemi's Pelicans and Orna/Arbiter's Sangheili Phantom deploy beside the player (scaling with the FOBs/AA batteries cleared in the open world), while Gorvane's Brutes call down a **Scarab from orbit** (`100pb_scarab_orbital`) onto the Citadel doorstep amid 3-way chaos (`control`).
9. **Playable Climax Battle:**
   - Bring down the Scarab and defeat **Captain Gorvane** guarding the Citadel gate to breach into `control_room`.
10. **Cutscene 6 — Control Room Confrontation:**
    - Inside `control_room` with the squaring countdown pulsing: Cortana's heartfelt, funny talk-down (`end` — *"when everything is squared, who comes to visit?"*) convinces Humble Corner to spare the universe so visitors still exist (*"Rarity, Reclaimer! It raises the value enormously!"*).
    - **Alternate branch:** if the player opens fire on Humble Corner anyway, a short playful Monitor/Sentinel skirmish plays out until he yields (*"Violence! In the good hall! Very well, I yield!"*).
11. **Post-Game Open Sandbox:**
    - *UNSC Level Best* stays in orbit, Humble Corner becomes a friendly wandering caretaker/visitor (`after`), and the world stays 100% playable indefinitely.

---

## Live In-World Cutscene Rules (Halo Co-op Style)

- **Camera restraint:** Keep ordinary banter in live gameplay with full player control. Reserve directed camera work for major story moments (the 6 core cutscenes + Lead B/C arrival reveals).
- **Interruption safety:** Watching players are invulnerable and input-locked; nearby hostile mob aggro and Creeper fuses freeze during the scene (no mid-cutscene deaths or explosions).
- **Co-op viewing:** Pull co-op teammates cleanly together into the shared cutscene camera.
- **Terrain & build safety:** Cutscene camera splines raycast against live world blocks and nudge smoothly around player-built structures so walls never clip the lens.
- **Skipping:** `"Hold Space/Esc to skip"` (host or all-players in co-op).

---

## Dialogue Engine Standards & Playtest Cases

- **Priority & Full-Clarity Audio:** Strict priority queue (`Story / Cutscene > Tactical / Base Alert > Ambient Minecraft Banter`). Main story, Chief/Cortana, Adeyemi radio, and Monitor lines must always play at full radio/HUD clarity — never attenuated or cut off because an entity drifted out of range.
- **Delivery & Natural Flow:** Review new scenes in context for voice emphasis, pauses, reply timing, and conversational rhythm (separate delivery/timing bugs from trigger bugs).
- **Playtest regression cases to fix:**
  - *Respawn before sleeping:* Cortana must never mention waking up in a bed unless the player actually respawned at an intact bed (including after a previously used bed was destroyed).
  - *Cow vs. pig line-of-sight:* Identify the actual mob in the player's crosshair/line of sight, and re-validate right before playback—dropping stale queued commentary if the player looked away while another line was playing.

---

## Next Creative Step (Scene-by-Scene Co-Writing)

Walk through **Cutscene 1 (Orbital Descent)** and **Cutscene 2 (Hatch Reveal)** shot by shot, draft the exact dialogue lines together (revisiting `"Just look down"` and locking what draws Chief out of the *Dawn* wreck), and approve each scene before moving on to Cutscene 3+ and generating the VoxCPM2 recording sheet.
