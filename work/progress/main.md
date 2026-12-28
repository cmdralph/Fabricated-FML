# Progress: main session

**Phases 0 to 3 are finished, phase 4 is under way** (28 December 2026). Start at "What is left" under phase 4.

## Where things are

| Branch | What it holds |
|---|---|
| `legacy-shared` | **work here.** All of phase 4 so far: the shared code, `forge/` and the Forge test mods. It holds `dev/phase-3` and `main` |
| `dev/phase-3` | the end of phase 3: the 26.x backend |
| `main` | the first commits only |

These three are on GitHub. There are no worktrees: `legacy-shared` is checked out in the main folder, with the downloads in `.cache`
(games, platforms, corpus mods) and the reference sources in `.refs`. What was generated and built is deleted and comes back with the
first build.

The way in: `main` takes `dev/phase-3`, then the shared code of phase 4; `forge/` goes to `legacy`. No pull request is open yet.

Only on the Mac: about 70 branches of finished tasks, whose commits are all in `legacy-shared`, and five with commits that aren't.
`fix-cache`, `hooks-clash`, `hooks-joined` and `hooks-load` were taken over in another form, and `dev/review-fixes` is an unbuilt draft of
fixes made since. None of them is needed.

## State of the game runs on 26.x
All 19 runs of `scripts/boot.sh` pass on 26.1.2, 26.2, 26.3 and 26.4.1 with one and the same build, those of NeoForge itself included.
Unit tests of the shared code (1,130 core, 47 loader-bridge, 291 tools) and of `ci/` (163) pass. `HookCheck` finds no clash with
Fabric API on any version. What `scripts/api-check.sh` still finds missing for our library is FML's early window and, up to 26.3,
constructors of data generators, which only run in a mod's own development.

## The corpus
Exit criterion: 80 % of the 50 mods pass on server and client on each version. Both rows with the probe, each on one build.

| | 26.1.2 | 26.2 | 26.3 | 26.4.1 |
|---|---|---|---|---|
| Pass both sides on NeoForge itself | 43 | 44 | 45 | 40 |
| Pass both sides on ours | **42** | **43** | **45** | **44** |

Every other mod is off with its reason, fails on NeoForge too, or is in [`docs/LIMITS.md`](../../docs/LIMITS.md):
- 26.1.2: Connector (off), Connector Extras (nothing to check), Forgified Fabric API, Kaleidoscope World Liquor, Kambrik, MaFgLib (off),
  MidnightControls (a Fabric mod too), Yes Steve Model on a Mac client.
- 26.2: Connector, Connector Extras, Forgematica, Forgified Fabric API, LibX, MaFgLib, Tweakerge.
- 26.3: ArPhEx, LibX, MaFgLib, Sophisticated Backpacks Create Integration, Tweakerge.
- 26.4.1: AnvilCraft, Starcatcher, Guard Villagers, Kotlin Lang Forge, TofuCraft Reload, Drippy Loading Screen.

As one pack (`ci/pack_run.py`), compared with the same pack on NeoForge: 78, 72, 74 and 72 mods load on both sides, with the same content.

## What a launch costs
- 72 mods on 26.4.1, on a Mac with other work: about 20 s for the first launch, 1.5 s for a cached one of the server and 0.7 s of the client.
- A damaged file in the cache is noticed, and its mod translated again.
- Phase 5 asks for 0.3 s for a cached launch with 100 mods.

## Phase 4
The design is in [`work/legacy/plan.md`](../legacy/plan.md), with one page for each area; read that page first, as it corrects them.
`scripts/build.sh 1.20.1` generates everything for Forge 47.4.32 from the published files.

**1.20.1.** On Forge itself the test mod passes on the server and in the client, and so do the first 17 mods of the corpus. On ours
`server`, `testmod`, `testmod-client`, `every-hook`, `every-hook-client`, `broken`, `on-fabric`, `on-fabric-client`,
`host-plain+joined-plain` and `host-testmod+joined` passed, but **the code has changed since and has not been built**: "let Fabric mods'
own rules count on 1.20.1" and the test mods with it. No mod of the corpus has run on ours yet.

**26.x with the shared code of this branch.** All four versions build, and on each `on-fabric`, `on-fabric-client`,
`host-plain+joined-plain` and `host-testmod+joined` pass. `on-fabric-fluid-travel` fails without its fixes, as it should (tried
on 26.1.2 and 26.4.1). The other runs of 26.x haven't been repeated since phase 3, but for `server` on 26.1.2.

**Tests.** All 216 tests of `ci/` pass on the newest commit. The last full pass of the shared code had 1,386 core, 48 loader-bridge and
486 tools tests, all green. After the last changes only the parts they touch ran: 240 of core (mixins and clashes) and 109 of tools (seams).

**Review.** The commits from "let a handler that finds nothing change nothing" on have fixes for what the last review found, and no one
else has looked at them yet. A review of them was started and stopped before it reported anything.

What is left, in this order:
1. Build 1.20.1 and its test mods, and repeat the runs above. Repeat `testmod-reference` too: the test mod asks Forge about a tag of its
   own fluid now.
2. Have the unreviewed commits reviewed in three parts: the clash check and the generator, the fluids on 26.x, the fixes for 1.20.1.
3. All shared tests: `scripts/gradle.sh -Pffml.mc=none :core:check :loader-bridge:check :tools:check`.
4. On 1.20.1 for the first time: `client`, `self-test` (has to fail), `every-class`, `every-class-client`, `language`,
   `language-reference`, `guard`, `guard-confirmed`, `guard-client`, `host-vanilla+joined-vanilla`, `host-content+refused-plain`, `idle`,
   `host-idle+joined-idle`, `reference`, `reference-client`.
5. All runs of 26.x, `idle` and `joined-idle` among them. Show once that `on-fabric-keys-client` fails without its fix.
6. The corpus on 1.20.1: the other 33 mods on Forge itself with the probe (`ci/corpus/probe/1.20.1`), then all on ours, from small ones
   (AI Improvements, Gravestone, Iron Furnaces, Farmer's Delight) to the client's. 40 of 50 have to pass.
7. `scripts/api-check.sh 1.20.1`.

## Known gaps
What a player meets is in [`docs/LIMITS.md`](../../docs/LIMITS.md). Besides:
- Some members of NeoForge's need code of the game's and aren't generated (`vanilla-code`); a mod that uses one is told. Constructors of
  the bow and crossbow goals, `MobEffect` with a function, `EntityFluidInteraction` with a fluid type (26.3) are among them.
- A library that runs out of time in its check costs 15 seconds at every launch. Not tried with a real jar.
- A NeoForge mod that itself asks the fluid methods NeoForge adds would fail where a Fabric mod's mixin keeps those hooks away. On 1.20.1
  no run covers the fluid notes with Forge's hooks left out.
- A sleep that the game refused and a mod allows runs `startSleepInBed` twice.
- The cost of the hooks that always load, and of the clash and library checks with many mods, isn't measured.

Smaller things nobody has settled:
- `LoaderRange` differs from Fabric Loader in rare cases with three or more alternatives.
- Enum extensions below Mixin's level 17001, and its rule for missing targets from 17004 on, aren't modelled in the checker.
- `needs.json` doesn't tie together anonymous classes whose maker's hook is left out. The list of methods that hooks no longer call hasn't
  been checked against other Fabric mods than Fabric API.
- The generator should refuse a hook that calls a left-out method which is static on one side only.
- 1.20.1: Forge's server passes the world's dimensions through their codec once more, sorts the creative tabs before the search trees and
  calls `TierSortingRegistry.init()`; ours doesn't. `CreativeModeTab$Builder.backgroundSuffix` is no longer set. `LevelDatMods` has no test.
- Suspected, not shown: `GameRendererMixin` may clash with Reach Entity Attributes, and Fabric mixins into the game's own body of
  `changeDimension` may miss. One client crashed natively (SIGSEGV) while quitting, once.
- The test mods' `sound` check needs an audio device, `configsync` only runs in `joined`, and `login` can hang a join it isn't answered in.

## Unverified
- `.github/workflows/check.yml` has never run on GitHub.
- Windows, a disk that is really full, and a launcher that swaps a library.

## Traps
- The game looks at no fluids around an entity where a chunk beside it isn't loaded. A test's entity belongs in the middle of a chunk.
- A mixin of ours into a hook that may be left out needs `require = 0`, and no `@Local` at a call that only the platform's version has
  where the build says "it would go into other methods".
- `*-client` runs need the world that their server run leaves.
- A mod that only calls one of NeoForge's methods loads no hook for it; one that overrides it does. A check of a hook needs the second.
- `scripts/heavy.sh` locks per worktree: never run heavy jobs in two worktrees at once.
- The disk is short of space: a corpus pass leaves about 10 GB a version in `run/`. Delete it once the results are committed.
- On a busy Mac a client falls behind its server. The harness and the probe count the world's ticks and drawn frames, so a check that
  goes by time alone will fail now and then.
- `HostileModTest manyConfigsOfTheSameMixinsEnd` can time out when the Mac is overloaded.
- "Method overwrite conflict" warnings in the log are expected.
- A client stuck while joining means that the task `fabricated-fml:neoforge_channels` never completed.
- `ci/corpus.py pin` answers from its own cache; `--fresh` asks Modrinth again. The jars are in `.cache/mods`. A new worktree has no
  `.cache` of its own: set `FFML_CACHE` to this one.
- `ci/corpus_run.py` wants the mods before the options: `ci/corpus_run.py 1.20.1 quark create --on platform --probe`.
- Corpus runs write into `ci/corpus/results/`: take the files over and commit them before the next merge.
