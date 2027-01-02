# Live cutscenes

Edit `fabric/src/main/resources/halo3mc/cutscenes.json`. Each ID identifies one part. A milestone in `campaign.json` or the operator command `/halo3 cutscene <id>` starts a sequence. Use a disposable test world for commands because some stages create permanent encounters and structures.

## Authoring

- Use a unique ID up to 64 characters. Give every shot a positive duration and cover `0` through `duration` exactly, without gaps or overlaps. The next shot owns a shared boundary.
- Positions are blocks relative to the stage anchor, ordered right, up, forward. The anchor yaw sets forward. `from` and `to` move the camera. `look` aims it. Optional `lookTo` moves the target over the shot. A live actor supplied by the stage takes priority over the authored target. `fov` is a positive scale.
- A `motion` array animates the staged focus prop. Use increasing `time` values in authored seconds starting at zero. Each `offset` is relative to the resting pose. End at `[0, 0, 0]` so the final frame matches the persistent prop. Only the rendered model moves. Collision stays at rest.
- Optional `next` chains another part at the same anchor. The chain shares a single skip and cleanup. Follow-up parts use their own camera and dialogue without restaging actors. Cycles and missing links are invalid.
- Set `scene` to a script ID. Each part stretches its shot and motion timing together to accommodate longer dialogue. The client warms the camera chunks and waits for the staged focus before starting dialogue. After eight seconds it logs a warning and uses the available scene. The server bounds protection with a timeout if a viewer disconnects or fails to acknowledge completion.

## Halo's own cutscenes

A cutscene with a `film` and a `room` instead of `shots` is one of Bungie's. `converter/h3ek/films.py` lists them (`FILMS`) and writes `films/<name>.json` and
`.eye`: the camera of every picture, who is there with which motion, light, sounds, effects and fades. `client/film/Reel` reads it, `client/film/Film` plays
it: actors are drawn in the world without being entities, each in light of his own (`HaloInputs.Mood`). `/halo3 campaign cutscene halo_epilogue` shows the
end of Halo 3 in the rooms it plays in, the map `dawn`.

- `python tools/films.py --mods <mods folder>` (or `tools\dev.ps1 films`) makes the jar with all of them out of your own Halo files and puts it into the game. It takes a minute or two.
- `python -m converter.h3ek.library --kit <kit> --out <library> --films` adds them to files that are there already.
- The Editing Kit has the music and the noises, but no voices: those are in the game. With `--voices <english.fsb>` they come along. Without it `films/voices.json`
  keeps what is missing, and `python -m installer.voices <mods folder>` puts it into the jar on a computer that has the Master Chief Collection. `tools/dev.ps1 install`
  does that by itself.
- Music and noises of the scenes come from four or six sides. The bank writes four down as one channel with a note of its own (`sounds.Bank`); `client/sound/Noise` adds front and back together.
- What is said is written below the picture, in the words of Halo's own subtitles.
- The rig's step `reel <name> <scene> <seconds>` stands still at a moment. A strip of such pictures is how a scene is looked at in full.
- An actor's motion in a shot is called `<motion>_<shot>`, and has him where he belongs. Lights go by the camera, or by the marker they hang on.
- The rooms were never lit; only lamps that move about shine in them. `Level.unlit` gives all of it the same glimmer.

## Our own scenes

A `film` that is not one of Bungie's is one of ours: `fabric/src/main/resources/halo3mc/films/<name>.film`. Nobody in them plays a recording. The script says who
is there, what they say, where they go and what the camera is to show; all the rest is made up as it goes, by `client/film/act`:

- `Troupe` is the acting. Everybody breathes, shifts his weight, walks, turns his head to whoever speaks (a moment late, and not all the time), turns round when somebody
  behind him speaks to him, stresses his words with his head and his hands, and listens. It goes by the time of the whole scene, so a cut never changes what somebody was doing.
- `Flesh` is a body: it finds the bones by what they are, looks, leans, and puts hands and feet somewhere. Marines, Elites, Brutes, Cortana and monitors all go through it.
- `Gesture` has what hands do, counted in lengths of one's own arm.
- `Lens` is the camera. It is told whom to show and how near, and finds its place: on the same side of two people all through a scene, off the line of their eyes, with room before
  a face, never through a wall or a shoulder. Out in the world it goes up and down with the ground and holds a white sheet beside itself (`FxLights.sheets`), so that no face is black.
- `Lamps` are what somebody hangs over the stage. `Screenplay` reads the script and makes the cuts where nobody says anything of them.

```
talk m08_ridge                                   # the words, by their name in the story script
cast chief masterchief holds assault_rifle
cast arbiter arbiter
mark village 0 -2 -40                            # a place with a name
chief at 0.6 0 facing village                    # the stage looks along -z, +x is its right
arbiter at -1.3 0.5 facing village
auto                                             # the cuts make themselves
cut wide chief arbiter from behind on village
say 1-9
fade out 1.2
wait 1.3
```

Time goes on with `say` and `wait`. All else happens at once: at the present moment, `+1.5` seconds after it, or `<0.8` seconds after the last `say` or `wait` began.

| | |
|---|---|
| `scene <name>` | begins another scene, elsewhere or later; what stands before the first of them holds for all |
| `room <map> at x y z turn d` or `room <map> <film>/<n>` | plays in one of Halo's maps, there or where that scene of Halo's is; without it the film plays where the story puts it |
| `cast <name> <id> [holds <gun>] [like <class>] [graph <g>] [as <temper>] [scale s] [floats] [hovers]` | somebody; `as` borrows how lively another one is, `floats` does without the ground, `hovers` has no legs |
| `prop <name> <id> at x y z [turn yaw pitch roll] [spin a b c] [drift x y z] [graph <g> plays <motion> rate r from n]` | a thing |
| `mark <name> x [y] z` | a place to look at, point to or walk to |
| `say [talk] n`, `say a-b` `[to <who>] [after s] [rest s] [quiet] [over]` | lines of the talk; `over` lets time stand, so that something can go on meanwhile |
| `wait s` | nobody says anything |
| `cut <kind> <who>…` | `tight`, `close`, `medium`, `full`, `two`, `wide`, `insert` (hands), `over a b` (past a at b), `pov`, `follow`, `lead` |
| … `[mm n] [push n] [orbit n] [crane n] [roll n] [height n] [away n] [low] [high] [cross] [still] [from front, behind, left, right or degrees] [on <target>]` | `push 0.1` goes a tenth nearer, `cross` changes sides, `on` is what it looks at besides |
| `cut at x y z [> x y z] on <target> [mm n]` | a camera where you want it |
| `auto` | makes all the cuts that are not written |
| `fade in s`, `fade out s`, `black`, `title "…"`, `shake n [over]` | every scene fades in and out by itself unless it says so |
| `light <who or all> [room k] from x y z rgb r g b [soft s]…` | light on somebody from one side; `room` is how much of the place's own is left |
| `lamp <name> at x y z rgb r g b [reach r] [to <target> cone d] [flicker f]`, `lamp <name> on <who>…`, `lamp <name> dims 0 over s` | something that shines on everything |
| `space sun … ring … > … over s through … [alone]` | the ring and the sun from outside |
| `sound <path>`, `stop <path>`, `fx <effect> on <who> [marker]` | |

What somebody does, after his name (or several: `chief,arbiter look village`):

| | |
|---|---|
| `at x z [facing …]`, `walks to …`, `runs to …` `[pace v] [leaves d] [facing …]` | to a place, a mark or somebody, as near as `leaves` |
| `faces <target>`, `looks <target>`, `looks freely` | all of him, or only his head; `up`, `down`, `left`, `right`, `ahead`, `away` are ways |
| `does <gesture> [to <target>] [left] [right] [for s] [much k]`, `stops` | `beat open sweep no count point offer grip stop shrug fist heart lap hip fold wave salute radio chin` |
| `holds ease`, `holds ready`, `holds aim <target>`, `takes`, `puts` | his gun; `takes` and `puts` have it come into his hands and go again |
| `plays <motion> [rate r] [from n] [once]`, `plays nothing` | a motion of ordinary play, such as sitting or kneeling; it goes over softly |
| `leans ahead [aside] [over s]`, `moves x y z [turn d] over s` | all of him about his feet; a thing, a monitor, or somebody who is thrown |
| `gone`, `here`, `shows <value> v [over s]` | |

- No motion of Halo's cutscenes is used for anybody, and none of their cameras. `converter/tests/test_films.py` sees to that.
- A word that nobody knows is an error with the line it stands in, and `FilmsTest` reads every film. It also says what `duration` belongs into `cutscenes.json`.
- Start the game with `-Dhalo3mc.films=<folder>` and a film is read from there anew whenever it begins. `/halo3 campaign cutscene <name>` plays one.
- The models and sounds come with `--films`, listed in `films/objects.json` next to the big `objects.json`.

## The run through the falling ship

`/halo3 campaign crash` plays the opening: the end of Halo 3, seven months later the film `adrift`, then the run. Each film can be skipped for itself. The end of
Halo 3 is left out when the files have no voices for it. `/halo3 campaign crash run` is only the run.

- `story/Fall` has the stages (`WAY`, `LOCKER`, `RUN`, `TUBE`, `DARK`), who is in it and when somebody is lost. `client/story/FallView` has everything one sees, hears and
  feels: the lengths that break away, lamps, fires, the leaning deck, the tubes and the land outside (`HaloSky.Space`). Nothing begins until everybody's files are in.
- `converter/h3ek/wreck.py` cuts the torn corridor out of the frigate, puts it before the open end of the level's, and makes every length of it a model of its own
  (`models/halo3mc/torn`). `Fall` and `wreck.py` both know how long it is.
- There is one ship, so one party at a time. Up to four, for there are four tubes.

## The wreck

A new campaign begins with all of it (`story/Opening`): the two films, the run, and then one wakes in the wreck. Without the film files it begins as it did before.

- `story/Wreck` looks for dry and fairly flat land, asking the world's generator before anything is there, and changes it a few milliseconds a tick while the film plays: the
  trench, the earth the ship pushed up, no trees under it. The ship is one `HaloProp` whose hull `wreck.py` cuts out of Bungie's whole frigate, with one deck left open. Kept with
  the world; what was not done when it was closed goes on later. There is one in a world.
- `story/Inside` has the rooms, which are the map `wreck`, the level of the films (`dawn`) as it is after the crash. A straight way through real dirt leads from the corridor to
  that deck and back, and at its end one sees the land that lies there: `Outlook` copies it from the overworld whenever somebody comes in, and the sky is the overworld's too, at
  its hour and turned the way the ship lies. `Blink` is the moment one sees nothing in between, white by day. `Inside.SHAPE` counts up when the rooms change, so that old worlds follow.
- `story/Arrival` is the first fight: a Phantom a while after somebody has climbed out. Its troops are `busy` (`Brain.busy`): they notice only who comes close, shoots or hurts one.
- `converter/h3ek/deck.py` adds to them what Halo never had, out of the level's own pieces: lengths of the corridor that lean more and more, down to a hall with the reactors and
  up to the top of the hull, and the cryo room once more as that hall. `story/Deck` knows where they are, sets the furniture down once in a world, and has the errand: after the
  first fight Cortana wants the power cell from down there carried to the antenna on the hull. Each way is shut by a door until the errand needs it (`Deck.Gate`), so nobody gets
  ahead of the story. Whoever takes something else in his hands drops the cell. What is lost comes back. Once it is in, the antenna takes six seconds to wake.
- The ship's collision is made of what is seen of it (`skin.py`), so one stands on its plates and not over them.
- Mouths move by Halo's own curves where Halo has them for a line (`lips.py`), and by the loudness of our recordings where not (`tools/story/lips.py`).
- To try it out: `/halo3 campaign crash wreck` has it come down near you, `/halo3 campaign crash wake` wakes you in it.

## Scenes out in the world

A film without a `room` plays wherever the story puts it: on the ground, its -z along the way somebody looks.

- `Scout.stands` looks for the evenest place near a spot, `Scout.over` for high ground that looks down on one, and `Scout.mows` takes away the grass before the camera.
- While one plays nobody who really stands there is seen.
- `landing:m02_landing_bare` is the scene `landing` with the words of another talk in its first part.

## Missions

`story/Saga` runs the missions that are played (`Chapter`), one after the other, in place of the steps of the old campaign. What counts is kept with the world, so that one can die,
leave or close the game. Each has one golden mark and one line that says what to do, which the key for the list of players shows again.

- `Foothold` is mission 2. Its base is a battery of the `Frontier` that the story holds on to (`Site.tells`) until the Marines have landed.
- `Builder` is mission 3: one of Halo's own towers, and the steps Humble Corner has put around it, which are worked out block by block (`way`, `steps`) and put up by `Raise`.
- `Chapter` has what they share: `find` looks for a place somewhere else, `plays` shows a film or has its words said, `comes`/`left`/`last` keep a fight, `person` keeps somebody with
  a name. `HaloMobEntity.guise` gives one of them a face out of a film, as `Commander` has.
- An actor of a film can hold a gun: `"holds": "assault_rifle"`.
- `/halo3 campaign anew` begins a mission as if nothing of it had ever been, its places too.
- `/halo3 campaign mission 2` begins it again, `/halo3 campaign goal 5` goes on to a goal of it.

## Verify

Close Minecraft first. From `fabric` with the project JDK, run these individually.

```powershell
.\gradlew.bat runRigClient -PrigMaps "-Drig.cutscene=opening"
.\gradlew.bat runRigClient -PrigMaps "-Drig.cutscene=spire_meeting,fob_drop"
.\gradlew.bat runRigClient -PrigMaps "-Drig.pilot=true"
```

`opening` starts a fresh campaign in the rig. It samples both parts, waits for the natural handoff and walks forward past the hangar sill. Other IDs stage individual scenes on generated terrain, capture three frames and exercise early close. Screenshots stay under the ignored rig directory. The pilot run captures the overview, the forward head-brow scope (2.2x optic with Halo targeting visor), and the dorsal top-turret optic looking down after swapping weapons. It checks that scope stays active across the switch, then toggles off.

The opening depends on the local converted ship model, its collision hull and native physics. The side deck avoids the open shaft pits. The landing search fits the full bay footprint to nearby surface heights without editing terrain. It cannot guarantee a clear hull on every steep, wooded or ocean seed.

## As heavy as Halo's people, as steady as its camera

Halo 3's own scenes were measured, and ours are made to the same numbers (Jan 1). Of Halo only these were taken, no motion:

| | Halo 3: half of them, one in ten less, one in ten more | Where it is with us |
|---|---|---|
| What the camera sees from top to bottom | 23 degrees, 11, 32 | `Lens`: 34 mm is the widest for people; a shot written wider steps back when there is room |
| How steady it is | nothing but what is written moves it | `hand` is 0 unless a film says otherwise |
| How long a shot lasts | 3.2 s, 1.3, 7.3 | the films; nobody cuts there and back within two seconds |
| A stroke of a hand | 0.5 s, 0.3, 1.1, at 0.65 m/s | `Troupe.share`, the seconds in `Gesture` |
| A head that turns by 45 to 100 degrees | 0.8 s, 0.4, 2.6; the chest goes along by a quarter | `Troupe.look`: every turn has its own haste, the shoulders follow later |
| A head that stays | never quite still, 2.7 degrees a second | `Troupe.look` |
| Walking | 1.3 m/s, 0.7, 2.5 | 1.35 unless a film gives a `pace` |

## Without a wait

A mission's scenes name it in `cutscenes.json` (`mission`). When somebody is on it the server says so (`Cutscene.soon`), and `Soon` reads their bodies, motions,
pictures and voices while he walks. When one is asked for, what he sees goes on, the bars come in over it, it goes dark for a quarter of a second, and out of
that the scene comes. `dark` is for those one comes to from somewhere else: black before and after. The log says how long each took to begin.

## The same people in play

`InPlay` puts the same acting on top of whatever somebody does in the world, within 26 blocks: he looks at whoever speaks, at a player who comes by and at those he stands with, talks with
his free hand, and his mouth moves, with our lines as with Halo's own shouts. Two who stand together talk now and then, enemies too, until they notice somebody: then
their heads come round, and one may point. In a fight only the mouth is left. `HaloMobRenderer` asks for it after a body has its bones; `Talks` and `HaloSound` say who speaks.
