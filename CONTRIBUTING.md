# Working on halo3mc

`README.md` says what it does and how to build it. Read that first.

## Never

- Commit, share or link to anything of Halo's, or anything made from it: models, textures, sounds, maps, text, pictures of
  the game, the converted library, or a jar that contains it. `.gitignore` keeps the usual ones out; look at what you commit
  all the same. Pull requests with such files are closed.
- Add voices made to sound like the games' actors, or cut out of the games. The lines in `sounds/story` are the mod's own.
- Add downloads of game files, or ways around buying the game.
- Take something out of a registry (blocks, items, entities, components) without adding it to `OldWorlds`: old worlds have
  to open without a warning.
- Weaken a test to make it pass.

Git looks out for this as well, once it is told to: `git config core.hooksPath .githooks`. Every commit then goes through
`tools/check.py`, which stops files of Halo's, jars, large files and whatever stands in your own `private/words.txt` (one word
in a line: names, addresses, folders of yours). What was public once stays public, so do this first.

## How the code is written

- Everything Halo comes out of the player's own files, numbers too. When the files do not say, tune it by feel and say so in
  a comment.
- Halo's place (x ahead, y left, z up) times 3.048 is Minecraft's (−y, z, −x); 45 of its health are 20 of ours.
  `arms/Arms.java` has both numbers.
- All converted files are read through `HaloFiles`, on both sides. The server must never touch a class of the client;
  `ServerSafetyTest` watches that.
- Drawing: nothing may be made or written to on the graphics card while a render pass is open.
- One way of doing each thing. When something is replaced, the old one goes, with its tests and its words.
- Comments are short and in plain words: what it is for and why it is so, not what the next line does.

## Checking

- `gradlew test runGameTest` in `fabric`; both read the converted library where the converter puts it.
- `python -m unittest discover -s converter/tests` for the converter.
