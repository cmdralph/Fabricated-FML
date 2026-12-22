# Progress: main session

**Phase 2 is being closed**, on branch `dev/phase-2`, local only. Phase 1 is approved (`dev/phase-0`). Nothing is pushed.

## Done
- Phase 0: `scripts/boot.sh <version>` boots a plain Fabric server and client on all five versions; a failing check fails the run.
- Phase 1: the test mod works on both sides on all four 26.x; a second launch translates nothing; SimpleBackups makes its backup.
- Phase 2:

| Criterion | Proved by |
|---|---|
| Malicious jars | `HostileJarTest`, `HostileModTest`, and an attack by reviewers who didn't write it |
| Identical bytes | `DeterminismTest` |
| Every cache key part | `CacheKeyTest` walks the components of `KeyParts` |
| Corpus pinned | `ci/corpus/<version>.json`: 50 mods and what they need, by SHA-512; `ci/corpus.py fetch <version>` |
| Seams ranked | [`docs/SEAMS.md`](../../docs/SEAMS.md), made by `scripts/seams.sh` |
| World guard | runs `guard`, `guard-confirmed`, `guard-client` |

## The corpus on 26.3, all mods in one server (22 December 2026)
44 of 61 load without C2ME, which stops the game (bundled mods and refused jars count); translating takes 7 s, 0.7 s from the cache. What stops the rest:
- Enum values added by a mod: Friends&Foes, Paraglider, Raided, SecurityCraft, Sophisticated Backpacks (and three that need them).
- Mixins whose target only NeoForge has: ArPhEx, CreativeCore (PlayerRevive needs it), Stardew Fishing.
- Their own mod language: Kotlin for Forge, KotlinLangForge. Class processors: LibX.
- C2ME fails in its config class while Mixin prepares; its parts name a parent config in the outer jar, which the checker looks for in
  their own jar only.
- LDLib2 passes with a doubt (its config has a plugin), then its mixin into a lambda of `ServerPlayer.openMenu` stops the server.

## Next command
- Phase 3: a corpus runner that starts each mod alone, then the seams in the order of `docs/SEAMS.md`.

## Known gaps
- 683 methods of the game call into NeoForge on 26.3. Five seams are written: lifecycle, entity join, friction, level tick, client tick.
- Not wired: networking, loot tables, data maps, load conditions, reload listeners, client rendering and model hooks, datagen.
- Not generated: 20 to 23 added methods per version that override one of the game's. They need seams.
- Adding constants to the game's enums is not supported, nor are FML's `dependencyOverrides`.
- FML's early loading screen is left out.
- The world guard says nothing for worlds played before it existed, or last played on NeoForge itself.
- The corpus holds loaders (Sinytra Connector, Forgified Fabric API) and mods for NeoForge's launcher. They count against the 80 %.

## Unverified
- `.github/workflows/check.yml` has never run on GitHub.
- The mixin checker follows Mixin 0.17.5's bytecode; its verdicts were not compared with Mixin in a running game, except in `broken`.
- 1.20.1 was only link-checked, against Java 25's classes.
- Windows, a disk that is really full, and a launcher that swaps a library.

## Traps
- `testmod-reference-client` needs the world `testmod-reference` leaves.
- "Method overwrite conflict" warnings in the log are expected.
- A newer Fabric API could bring a clash of default methods that only the build's check for the pinned one would show.
- `ci/corpus.py pin` answers from its own cache; `--fresh` asks Modrinth again. The jars are in this worktree's `.cache/mods`.

## Blockers
- None.
