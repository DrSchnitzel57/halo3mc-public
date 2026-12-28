# Halo 3.5 Survival Campaign — Story & Flow Bible

Locked creative direction and full scene-by-scene campaign flow co-written with the project owner. Keep the dry, authentic Bungie-era Halo tone — laconic, dead-serious Chief (with calm, dry full sentences, never chatty), sharp observant Cortana, fussy endearing 16807 Humble Corner, dry unflappable Commander Adeyemi, menacing Captain Gorvane, and noble deadpan Sangheili.

- Existing 418 recorded lines live in `tools/story/part1.txt`–`part6.txt` (never shift existing line indices).
- Approved new campaign scenes live in `tools/story/part7.txt` (Part 10).
- Approved new Minecraft 26.3/26.4 mob reactions, playtest fixes, and cross-mod interactions live in `tools/story/part8.txt` (Part 11).
- Run `python tools/story/sheet.py <out_folder>` to rebuild `story.json` and export both the full sheet and a filtered `New voice lines.txt` / `New voice lines table.csv` containing **only** the lines without `.hks` files yet.

---

## Cast

- **Master Chief:** Deep, calm, dead-serious dry humor — laconic, occasionally dropping a full 5–10 word deadpan sentence (*"I've walked away from worse landings."*, *"I'll stay off the grass."*).
- **Cortana:** Quick, warm, clever, dryly baffled by Minecraft physics. **Discovers things naturally** from what she sees and intercepts (never omniscient). **Has her own power** — no power-restoration errands.
- **16807 Humble Corner:** Lonely, vain, fussy 100,000-year-old architect Monitor whose fine tools broke in the first century, so he placed 200 quadrillion 1-meter "units" by hand. Genuinely proud of his ring and earnestly thinks "squaring" the universe is a favor.
- **Commander Adeyemi (*UNSC Level Best*):** Grounded, dry UNSC officer leading a joint post-Halo 3 UNSC–Sangheili task force that followed the ring's beacon. Supported by Marines (`Private Dunn`, `Sergeant Vance`, `Corporal Ruiz`).
- **Captain Gorvane:** Stranded Brute Chieftain trying to seize the ring's Activation Index to fire the "Sacred Forge." Supported by Grunts (`Yaptik`, `Flup`).
- **The Arbiter & Sangheili (`Commander Orna 'Rethan`, `Kesh 'Varo`):** Lore-accurate to Halo 3's ending — the Arbiter made it back to Earth in the front half of the *Dawn* and was **already aboard Adeyemi's *UNSC Level Best*** on a joint mission when their Sangheili Phantom got scattered during arrival.

---

## World Mode & Open-World Rules (Halo Infinite Hybrid)

- **Dedicated World Mode:** Launched via a **"Survival Campaign"** button on the Halo main menu (creates fresh random-seed Minecraft worlds wired specifically for the campaign). Ordinary **"Singleplayer"** worlds remain pure vanilla sandbox with no forced story.
- **Zero random day-timers:** Never interrupt building or mining with timed Monitor pop-ins.
- **Marines wait for `radio`:** No UNSC Marines spawn in the wild until *after* Chief's first Brute fight triggers Adeyemi's *"Wait, Sierra-117?!"* exchange (`radio`) and Chief clears the first FOB.
- **Open-world freedom + payoff:** FOBs, AA batteries, rescues, Flood Nests, HVT Brutes, and building are always freely playable; major story cutscenes sit at marked landmarks the player chooses when to activate. Clearing FOBs/AA batteries strengthens Adeyemi's orbital drops & Sangheili reinforcements and weakens Citadel defenses.
- **Flood stay forever:** Once the Brutes break the Nether vault in Act 3, Flood prowl at night and build Nests permanently (even after beating the campaign).
- **Scarab ownership:** Capturing a Scarab in the Brute Scarab Yard unlocks **FOB Scarab repair and recall/re-drop** at cleared FOBs so you can drive your Scarab across the whole sandbox world and bring it to the final battle.
- **Zero-grind Minecraft crossovers:** Mining/crafting stay optional bonuses. The Nether Breach Portal is already lit by Gorvane's Brutes; the End "Draft Void" has a pre-built Forerunner Slipspace Gate.

---

## Full 4-Act Campaign Flow & Live Cutscenes

### Act 1 — Crash & First Contact
1. **Cutscene 1 (`dawn_orbit`):** Direct Halo 3 pickup — cryo wake aboard the severed rear half of the *Forward Unto Dawn* → normal-looking Halo ring from orbit → fiery descent → hard cut to black on impact → existing `cortana_wake_a1` in the dark.
2. **Playable *Dawn* Wreck (`dawn_interior`):** Control returns inside a large, working *Dawn* wreck (permanent home base; armory gear ready immediately).
3. **Cutscene 2 (`dawn_hatch`):** Triggered when Chief forces the jammed main hatch (or steps out a hull breach) → 2 seconds of silent panorama over the live generated blocky terrain → Chief & Cortana react → Covenant Phantom banks over a nearby ridge.
4. **First Contact & FOB Drop (`radio` → `firstbase` + `dawn_war_table`):** First Brute fight triggers Adeyemi's existing `radio` exchange → taking the first FOB triggers **Cutscene 2B (`fob_drop`)** as a UNSC Pelican drops Vance/Dunn/Ruiz + a Warthog + a supply crate with a prototype **Grappling Hook** tucked on it (triggering existing `hook` when fired) and links the *Dawn*'s War-Table / Map (`M`).

### Act 2 — "Units, Not Blocks", Gorvane's Relays & Reuniting with the Arbiter
5. **Cutscene 3 (Survey Spire: existing `monitor` + `spire_leads`):** Player activates the Survey Spire whenever ready → meets 16807 Humble Corner → Brute comms flicker red (`"Gorvane claims this forge!"`) → Cortana marks Gorvane's Relay Stronghold.
6. **Cutscene 4 (Relay Stronghold: `gorvane_relay`):** Restoring Gorvane's hijacked Relay drops Brute jamming, intercepts Gorvane bragging about tunneling through *"the fire-realm"* to bypass Humble Corner's front vault doors, and lets Adeyemi lock onto the scattered Sangheili Phantom.
7. **Cutscene 5 (Sangheili Rally: existing `e_meet` + `e_arbiter` + `sangheili_ally`):** Breaking the Brute siege around the crashed Sangheili Phantom reunites Chief with **The Arbiter** (solo), **Commander Orna 'Rethan**, and **Kesh 'Varo** (in co-op when P2 is already Arbiter, skips `e_arbiter` and joins with Orna's Elite strike team).
8. **Open-World Milestone — Brute Scarab Yard (`scarab_yard_arrive` → existing `ownscarab` + `scarab_yard_claimed`):** Clear the deck crew of a patrolling Brute Scarab to hijack it and unlock **UNSC FOB Scarab repair & recall**.
9. **Bonus Early Nether Guard (`nether_early_warn`):** If a player lights their own Nether Portal before Act 3's vault breach, Humble Corner zips in (*"Whoa, whoa, whoa! You definitely cannot go in there!"*) and puts a temporary shimmer-lock over his "unfinished utility sub-level" until the Brutes break in.

### Act 3 — "The Unveiling" & The Nether Index Heist
10. **Cutscene 6 (Spire Overlook: existing `secret` + `index_plan`):** Humble Corner cheerfully admits firing the ring will **square the entire universe into 1-meter cubes** (`"Everybody is round until they are not."` / Adeyemi: `"I'm going to need that in writing."`). Chief & Cortana head to Humble Corner's **Index Vault** to pull the Activation Index and lock down the Control Room.
11. **Cutscene 7 (Index Vault Breach: `vault_breach`):** Front doors are still locked, pedestal is empty, and a glowing purple obsidian portal is blasted into the back wall — Gorvane's Brutes used the Nether as a backdoor, grabbed the Index, got ambushed by the Flood inside the Nether, and lost the Index to the Flood! From this moment on, **Flood spread into the Overworld at night & form Flood Nests permanently**, and the Nether is open.
12. **Nether Raid (`nether_raid_enter` → `nether_index_grab` → Cutscene 8 `nether_return`):** Because breaking the portal would trap the Index inside the Nether, Chief steps straight through the lit Vault portal, fights through the Flood-overrun Nether flank outpost to recover the Index, and sprints back to the Overworld.

### Act 4 — "Two Scarabs!" Citadel Assault, Control Room Finale & Optional "Draft Void"
13. **Cutscene 9 (Citadel Staging: existing `control` + `citadel_two_scarabs`):** Your captured Scarab, Adeyemi's Pelicans (Marines + Warthogs/Scorpion/Hornet scaling with open-world clears), and Orna/Arbiter's Sangheili Phantom rally at the Citadel — Gorvane sees you arrive with the Index and drops **TWO Scarabs** from orbit plus a mini Brute army!
14. **Playable Climax Battle (`citadel_gorvane_down`):** Scarab + UNSC/Elite armor vs. Two Brute Scarabs + Gorvane's army; bring down the walkers and Captain Gorvane at the gate to unlock the Control Room.
15. **Cutscene 10 (Control Room: existing `end` + `postgame_flood`):** Inside `control_room`, Cortana talks Humble Corner down (*"when everything is squared, who comes to visit?"*) — or if you shoot him, a short playful Sentinel/Monitor skirmish ends with `"Violence! In the good hall!"`. Post-game sandbox stays 100% live (Flood, Brutes, Scarabs, building).
16. **Optional Side Operation — "The Draft Void" (The End: `draft_void_gate` → `draft_void_enter` → existing `dragon`/`dragondead` → `draft_void_done`):** Pre-built Forerunner Slipspace Gate (zero Eye-of-Ender grind) into Humble Corner's "Early Drafts Void" to fight his "failed Banshee" Ender Dragon with Halo weapons and allies for a reserve locker reward.

---

## Live Cutscene & Dialogue Engine Rules

- **Cutscenes (Halo Co-op Style):** Ordinary banter stays in live gameplay with full player control. During directed cutscenes: watching players are invulnerable and input-locked; nearby hostile mob aggro & Creeper fuses freeze; co-op teammates pull into the shared scene together; camera splines raycast/nudge around player-built blocks; `"Hold Space/Esc to skip"`.
- **Strict HUD Visibility Rule (ALL Mob & World Reactions):** Never trigger a mob/world reaction just because an entity or feature is nearby (behind a wall, behind the player, or off-screen). Require the target to actually be **visible in the player's HUD/view frustum with unobstructed line of sight** (crosshair/central cone), and **re-validate right before playback** — dropping stale queued commentary if the player already looked away!
- **Verified Playtest Fixes:**
  - *Bed respawn (`death` vs `death_nobed`):* Only play `death` (mentioning a bed) when the player actually respawned at an intact bed; otherwise play `death_nobed`.
  - *Pig / Cow / Sheep split:* Route Pig → `pig` talk 0, Cow → `pig` talk 1, Sheep → `sheep`, matched strictly against the mob actually in the player's crosshair/HUD.
- **Priority & Audibility:** `Story / Cutscene > Tactical / Base Alert > Ambient Minecraft Banter`. Story, Chief/Cortana, Adeyemi radio, and Monitor lines always play at full radio/HUD clarity (never attenuated by NPC distance).
