# Progress: main session

**Phase 2 has started**, on branch `dev/phase-2`, local only. Phase 1 is done and approved (`dev/phase-0`). Nothing is pushed.

## Done
- Phase 0: `scripts/boot.sh <version>` boots a plain Fabric server and client on all five versions; a failing check fails the run.
- Phase 1, all on the same commit and all passing:

| Run | Where | Proves |
|---|---|---|
| `testmod` | server, four 26.x | the test mod's seven checks; the second launch translates nothing |
| `testmod-client` | client world, four 26.x | the same on both sides, and a client-only member |
| `broken` | server, four 26.x | three broken mods are disabled with the right reason, the game starts |
| `on-fabric` | server, four 26.x | a mod that requires a Fabric mod; an item with its own entity |
| `published` | server, 26.3 | SimpleBackups makes its backup |
| `testmod-reference`, `-client` | real NeoForge 26.3 | the checks ask for what NeoForge does |

- `scripts/api-check.sh` counts what the API jars and our runtime library miss (`build/api-check/`).
- Two reviews by others. What they confirmed is fixed.

## Next command
- Phase 2's missing parts: world guard, corpus, coverage list with ranked seams, tests of every cache key part.

## Known gaps
- 683 methods of the game call into NeoForge on 26.3. Five seams are written: lifecycle, entity join, friction, level tick, client tick.
- Not wired: networking, loot tables, data maps, load conditions, reload listeners, client rendering and model hooks, datagen.
- Not generated: 20 to 23 added methods per version that override one of the game's. They need seams.
- Adding constants to the game's enums is not supported, nor are FML's `dependencyOverrides`.
- FML's early loading screen is left out.

## Unverified
- `.github/workflows/check.yml` has never run on GitHub.
- The mixin checker follows Mixin 0.17.5's bytecode; its verdicts were not compared with Mixin in a running game, except in `broken`.
- 1.20.1 was only link-checked, against Java 25's classes.
- A cache folder that can't be written ends the launch with Java's own message.

## Traps
- A client run needs the harness jar: `scripts/heavy.sh scripts/gradle.sh -Pffml.mc=<v> :harness:<v>:build`.
- `testmod-reference-client` needs the world `testmod-reference` leaves.
- "Method overwrite conflict" warnings in the log are expected.
- A newer Fabric API could bring a clash of default methods that only the build's check for the pinned one would show.

## Blockers
- None.
