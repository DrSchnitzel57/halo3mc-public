# Contributing

See [README.md](README.md) for setup and build instructions.

## Repository Hygiene

- Keep Halo game assets, converted output (`fabric/run/resourcepacks/`), build jars, and local private notes out of git.
- Enable the pre-commit check once per clone: `git config core.hooksPath .githooks`.
- Run `python tools/check.py --all` before pushing. You can list personal strings to block (one per line) in gitignored `private/words.txt`.
- Do not include downloads of game files or workarounds for owning the game.
- Do not add voice lines extracted from or imitating the games' actors. Story lines under `sounds/story/` are original to this mod.

## Code Conventions

- **Halo fidelity:** Derive values, stats, and behavior from Halo 3 tag data wherever available. When tuning by feel, note it in a short comment.
- **Units:** Halo `(x ahead, y left, z up) * 3.048` maps to Minecraft `(-y, z, -x)`. 45 Halo health equals 20 Minecraft health. Constants live in `arms/Arms.java`.
- **Asset access & side safety:** Read converted assets through `HaloFiles`. Server-loaded classes must never reference client-only classes (`ServerSafetyTest` enforces this).
- **Rendering:** Do not allocate or upload GPU resources while a render pass is open.
- **World compatibility:** Whenever removing a block, item, entity, or component from a registry, add a migration entry to `OldWorlds` so existing worlds load cleanly.
- **Keep it simple:** Prefer one clear implementation per feature; remove replaced code and its obsolete tests. Keep comments brief and focused on *why*.
- **Tests:** Never weaken a test to make it pass.

## Testing

- Unit tests & GameTests: `cd fabric && ./gradlew test runGameTest` (on Windows, `.\gradlew.bat test runGameTest` or `.\tools\dev.ps1 test-all`).
- Converter tests: `python -m unittest discover -s converter/tests`.
- Repo check: `python tools/check.py --all`.
