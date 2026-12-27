# halo3mc

Halo 3 inside Minecraft Java 26.3: its guns, shields, movement, enemies, vehicles, Scarab, maps, matches, sounds and
menus, in an ordinary Minecraft world that stays one. A free Fabric mod by fans, for people who own Halo 3.

> **Not an official product.** Not affiliated with, endorsed or sponsored by Microsoft, Halo Studios, Bungie or Mojang.
> Halo and Halo 3 are trademarks of Microsoft; Halo 3 © Microsoft Corporation. Microsoft's rules for what fans make are at
> <https://www.xbox.com/developers/rules>.

**There is nothing of Halo's in this repository:** no models, textures, sounds, maps or text of the game. A
converter reads all of that from Halo 3 files you own and puts it into a folder on your own computer. That is for you alone: never
share what it makes, nor the jar that contains it.

**This is an early alpha.** The survival world, the 24 maps and their games can be played. All nine campaign levels can be
walked, built and fought in, but only The Covenant has its story so far, and the others are little tested. The heaviest
battles slow down on older machines. Expect bugs, and keep copies of worlds you care about.

## What you need

| | |
|---|---|
| Minecraft Java 26.3 | with Fabric Loader 0.19.5 or newer and Fabric API |
| Java 25 | to build |
| Python 3.12 or newer | with `numpy`, `scipy` and `Pillow` (`pip install -r requirements.txt`) |
| `H3EK.7z` | the Halo 3 editing kit, free on Steam for owners of The Master Chief Collection |
| `halo3/fmod/pc/english.fsb` | out of your own installed Master Chief Collection, for voices; without it only the story has any |

About 35 GB of free space besides the kit for everything, of which the 20 GB in `data/h3ek/files` can go once it is done. The
result is 14 GB with all levels and 3 GB with one.

## From nothing to playing

0. Get the code, with `git clone` or as a zip from *Code* on the page of this repository, and open a terminal in its folder.
   Everything below is typed there.

1. Convert the files. This takes hours, most of it for the nine campaign levels (Halo alone took two on an old machine with two
   cores); if it is interrupted, run it again and it carries on. `--levels the_covenant,halo` takes only those, `--levels none`
   leaves them all out, and you can add others later. It wants 8 GB of memory.

   ```
   python -m converter.h3ek.library --kit path/to/H3EK.7z --voices path/to/english.fsb
   ```

   It writes `fabric/run/resourcepacks/Halo3-Converted`. The last line says `complete`.

2. Build the jar.

   ```
   cd fabric
   gradlew localAllInOneJar localPacks
   ```

   `fabric/build/libs/halo3mc-…-all-in-one.jar` is the mod and your files in one, with four maps; `halo3mc-maps-….jar` has
   the other twenty, and each campaign level has a jar of its own (`halo3mc-the-covenant-….jar`). Put those you want in
   `mods` next to Fabric API. (`gradlew build` makes the jar without any files; it looks for them in the game's own
   `resourcepacks/Halo3-Converted`.)

3. Start the game. The menu is Halo's own.

A dedicated server takes the same jar. Give the game 8 GB of memory and `-XX:+UseZGC`: a new world makes so much garbage
that Java's usual way of clearing it up shows as a small hitch every other second.

## Playing

| Key | |
|---|---|
| Left button, right button | fire, zoom (or the second gun) |
| R, F, G, H | reload, hit, throw a grenade, next kind of grenade |
| C | grappling hook |
| X | the light on the helmet |
| E | into a machine and out of it, swap what is on the ground |
| Space, Ctrl | brake, boost; in a Banshee Space with A, D or S rolls and loops |
| V | held: dig and hit as in Minecraft with a gun in hand |
| M | places you know |
| O | Halo's settings: who you are, what comes to you, what breaks |
| N | the Forge, in creative |

With anything but a Halo thing in hand, everything is plain Minecraft.

- **The wild.** Patrols, dropships and Flood come by; camps, crashed ships, gun positions and outposts stand in new land.
  Clear one out and it is yours. Nothing is built into land that already exists.
- **Matches.** *Custom Games* in the menu, or `/halo3 match lobby`: Slayer, Capture the Flag, Oddball, King of the Hill,
  Infection, Firefight, Assault, Territories, Juggernaut, VIP and battle royale, on all 24 of Halo 3's maps, on fresh land of
  Minecraft's or on maps you build yourself, with bots, friends or both. The lobby from the
  main menu is open to your own network: friends with the same mod find it under *Matchmaking* and land in it.
- **Campaign.** *Custom Games*, *Campaign*, or `/halo3 map visit the_covenant`: a whole level of Halo 3 as a world of blocks one
  can dig and build in, alone or with friends. Bungie's own scripts bring the squads, dropships, doors and music as one gets
  further. The lobby asks where to begin, at the beach or at one of Halo's two rally points, and how hard it is to be;
  `/halo3 map story begin 0`, `1` or `2` does the same. *Just the world* leaves the story out: a level to dig, build and fight in,
  with every door and lift working (`/halo3 map story none`). `/halo3 map story off` lets a story rest, `/halo3 map go <place>` leads to
  any marked place, `/halo3 map reset` puts every block back and begins anew. Whoever dies comes back where the story last
  saved, with everything he had. Minecraft's *Show Subtitles* shows what is said; the last blocks before the end of the level
  hold, whatever is fired at them.
- **Looking around.** *Halo maps and matches* on the pause menu, then *Look around*: any map or level to do as you like in.
  Only The Covenant has its story so far.
- **Commands.** `/halo3 help`.

## Where things are

| | |
|---|---|
| `converter/h3ek` | reads the kit's own files and writes the library; each file says at its top what it makes |
| `fabric/src/main` | the mod |
| `fabric/src/test`, `fabric/src/gametest` | tests with and without a running world |
| `tools` | writes recipes, advancements and block files, and the sheet of the story's lines |
| `CONTRIBUTING.md` | rules for whoever works on this |

## License and thanks

The code is under the MIT license, see `LICENSE`. That covers the code in this repository and nothing of Halo's: what the
converter makes out of your files stays Microsoft's.

It stands on [Fabric](https://fabricmc.net), [jolt-jni](https://github.com/stephengold/jolt-jni) and
[Jolt Physics](https://github.com/jrouwe/JoltPhysics), and the converter on NumPy, SciPy and Pillow; the first three under MIT and Apache-2.0 licenses, the others under their own.
The voices of the survival story were made for this mod with an AI voice tool (VoxCPM2). They are not recordings of the games'
actors, and nothing of theirs is in here.

The Halo 3 Editing Kit is Microsoft's, given out free on Steam to owners of The Master Chief Collection.
