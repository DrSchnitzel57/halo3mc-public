# Working on halo3mc

Fabric mod for Minecraft Java 26.4.1 that rebuilds Halo 3 inside ordinary Minecraft worlds from locally converted Halo 3 files the user owns. Read `README.md` first, then `docs/HANDOFF.md` and `docs/PLAN.md`.

## Goals

- Looks, sounds, moves, and plays like Halo 3 while keeping ordinary Minecraft gameplay intact when not holding Halo items.
- Derive values, stats, and assets from Halo 3 tag data wherever available. When tuning by feel, note it in a short comment.
- Target 60 FPS in big fights on an i9-9900 with a TITAN X (Pascal) and 4 GB RAM allocated (8 GB + `-XX:+UseZGC` recommended for playtesting).
- Gameplay stays approachable: fighting earns everything, mining is a bonus, no upkeep meters.

## Never

- Commit, push, or publish Halo assets, converted outputs, build jars, screenshots of the game, or local-only files (`data/`, `private/`, `fabric/run/`, `fabric/build/`, `.7z`, `.map`, `.fsb`, `.hkm`, `.h3tx`, `.hka`, `.hks`, `.ogg`, jars).
- Publish jars or releases without the project owner's decision.
- Change the user's Minecraft settings (FPS limit, VSync, graphics backend, etc.).
- Modify or delete worlds, or delete old jars permanently without asking. Rename the previous main jar to `.jar.disabled` when installing a new one.
- Copy jars or run heavy builds while Minecraft is running.
- Remove a registry entry (blocks, items, entities, components) without adding it to `OldWorlds`.
- Weaken a test to make it pass.

## Code Conventions

- Halo coordinates `(x ahead, y left, z up) * 3.048` map to Minecraft `(-y, z, -x)`; 45 Halo health = 20 MC health. Constants live in `arms/Arms.java`.
- Read converted assets through `HaloFiles` on both sides. Server-loaded classes must never reference client-only classes (`ServerSafetyTest` enforces this).
- Never allocate or upload GPU resources while a render pass is open.
- One clear implementation per feature; remove replaced code and its obsolete tests. Keep comments short and focused on *why*.

## Windows Dev Workflow

- Use `tools/dev.ps1` (reads optional gitignored `private/local.json` for `javaHome` and `instanceDir` and prefers `.venv\Scripts\python.exe`):
  - `.\tools\dev.ps1 check` — runs `tools/check.py --all`, `git status -sb`, and `git remote -v`.
  - `.\tools\dev.ps1 test-converter` — runs `python -m unittest discover -s converter/tests`.
  - `.\tools\dev.ps1 test` — runs `gradlew.bat test` (255 unit tests).
  - `.\tools\dev.ps1 gametest` — runs `gradlew.bat runGameTest` (160 live-server GameTests).
  - `.\tools\dev.ps1 test-all` — runs all four checks in order.
  - `.\tools\dev.ps1 client` — runs `gradlew.bat runClient` on the GPU.
  - `.\tools\dev.ps1 build -Classifier remaster22` — builds `localAllInOneJar` and reports size + zip entry count.
  - `.\tools\dev.ps1 install -Classifier remaster22` — checks Minecraft is closed, validates the jar, disables the old main jar (`.jar.disabled`), and installs the new one.
  - `.\tools\dev.ps1 logs` — prints backend/GPU info, WARN/ERROR counts, and recent frame summaries from instance logs.
- After changing `converter/`, rebuild the converted library with the game closed and inspect what changed.

`docs/FEEDBACK.md` tracks playtest feedback and what to preserve.

## Repository

- All code and docs live in `https://github.com/DrSchnitzel57/halo3mc-public` branch `main`.
- Only `private/` (`private/local.json`, `private/words.txt`) stays local and gitignored.
- Always check `git remote -v` and run `python tools/check.py --all` before pushing.
- Never change the local git `user.name` (`halo3mc`) or `user.email` (`noreply@invalid`).
- Only one agent works at a time: pull first, push at the end.
