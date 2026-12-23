# Progress: main session

**Phase 2 is finished**, on branch `dev/phase-2`, local only (23 December 2026). Phase 1 is approved (`dev/phase-0`). Nothing is pushed.
Phase 3 begins on `dev/phase-3`.

## Done
- Phase 0: `scripts/boot.sh <version>` boots a plain Fabric server and client on all five versions; a failing check fails the run.
- Phase 1: the test mod works on both sides on all four 26.x; a second launch translates nothing; SimpleBackups makes its backup.
- Phase 2:

| Criterion | Proved by |
|---|---|
| Malicious jars | `HostileJarTest`, `HostileModTest`, `HostileSizeTest`, `SettlingTroubleTest`, and attacks by reviewers who didn't write it |
| Identical bytes | `DeterminismTest` |
| Every cache key part | `CacheKeyTest` walks the components of `KeyParts` |
| Corpus pinned | `ci/corpus/<version>.json`: 50 mods and what they need, by SHA-512; `ci/corpus.py fetch <version>` |
| Seams ranked | [`docs/SEAMS.md`](../../docs/SEAMS.md), made by `scripts/seams.sh` |
| World guard | runs `guard`, `guard-confirmed`, `guard-client` |

Last full check: the unit tests, the tests of `ci/`, and 100 checks in the game on each of the four versions, all passed.

## The corpus on 26.3, all mods in one server
44 of 61 load without C2ME, which stops the game (bundled mods and refused jars count). On this Mac, busy with other work, translating
took 24 s and the start from the cache 1.3 s; 7 s and 0.7 s when it had less to do. Phase 5 asks for 0.3 s.

## Next command
- `git switch dev/phase-3`: `ci/corpus_run.py` starts each corpus mod alone. Then the causes of its failures, most mods first.

## Known gaps
- 683 methods of the game call into NeoForge on 26.3. Five seams are written: lifecycle, entity join, friction, level tick, client tick.
- Not wired: networking, loot tables, data maps, load conditions, reload listeners, client rendering and model hooks, datagen.
- Not generated: 20 to 23 added methods per version that override one of the game's. They need seams.
- Adding constants to the game's enums is not supported, nor are FML's `dependencyOverrides`.
- FML's early loading screen is left out.
- The world guard says nothing for worlds played before it existed, or last played on NeoForge itself.
- A broken library is checked again beside each add-on that has an access transformer, about a second each on the first launch.
- A refused jar that ran out of time costs its 15 seconds again at each launch, and once more for its second chance; up to four times
  where it is slow beside some mods only.
- The settling is no search for the best set: made-up folders of copies that need one another can lose one that would have fitted.
- Mods of one jar may be lost on account of one another: a jar that is out is tried again only as a whole.
- Two jars that need each other's classes without saying so, together with a clash of libraries, may both stay out.
- Several crafted jars together may use up another mod's share of memory. Data in pack overlays isn't counted in the ranking.
- The corpus holds loaders (Sinytra Connector, Forgified Fabric API) and mods for NeoForge's launcher. They count against the 80 %.

## Unverified
- `.github/workflows/check.yml` has never run on GitHub.
- The mixin checker was compared with Mixin 0.17.5 itself on 29 small cases outside the game, and in the game only in `broken`.
- 1.20.1 was only link-checked, against Java 25's classes.
- Windows, a disk that is really full, and a launcher that swaps a library.

## Traps
- `testmod-reference-client` needs the world `testmod-reference` leaves.
- "Method overwrite conflict" warnings in the log are expected.
- A newer Fabric API could bring a clash of default methods that only the build's check for the pinned one would show.
- `ci/corpus.py pin` answers from its own cache; `--fresh` asks Modrinth again. The jars are in this worktree's `.cache/mods`.

## Blockers
- None.
