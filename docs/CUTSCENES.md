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

A `film` that is not one of Bungie's is one of ours: `fabric/src/main/resources/halo3mc/films/<name>.json`, put together by `client/film/Cut` from
what Halo's scenes hold: their actors, motions, rooms and cameras. The comment at the top of `Cut` explains every field. `/halo3 campaign cutscene adrift`
plays the opening of the story.

- A scene names its `talk` in the script. A shot lists which `lines` are said in it and is as long as they need; nothing is stretched.
- A camera is one of Halo's (`"film": "epilogue/2/1"`, from a picture on, at a rate) or our own `keys`.
- A shot with a `title` is a black picture with those words in the middle, in Halo's letters.
- Start the game with `-Dhalo3mc.films=<folder>` and a scene is read from there anew whenever it begins. Only the JSON has to change then.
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

- Everybody walks on the ground as the world made it, and the camera goes up and down with whoever `on` names.
- Motions come from the graphs of the library (`brute/brute` has kneeling, pointing, cheering and much more) or from Halo's other cutscenes. `films.BORROWED` names those, and
  `films.MOVES` and `ALSO` say what of them is taken along. With `HALO3MC_BENCH=base` the converter takes a whole one, which `/reel` in the rig then shows.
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
