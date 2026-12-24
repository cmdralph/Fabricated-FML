# Progress: main session

**Phase 3 is finished** (24 December 2026), **phase 4 has begun.** Phases 0, 1 and 2 are finished. Everything is local; nothing of
the phases is pushed.

## Where things are

| Branch | Worktree | What it holds |
|---|---|---|
| `dev/phase-3` | none | the end of phase 3: the 26.x backend |
| `p3-hooks` | `wf_91e47484-d3a-1` | the same; builds and game runs of 26.x, and `.cache`, which every run of every worktree uses |
| `legacy-shared` | `legacy-shared` | phase 4, with all that is merged of it: the shared code and `forge/` |
| `legacy-inputs` | `legacy-inputs` | faults in the shared code that the review of the 1.20.1 design found; being reviewed |
| `forge-testmods` | `forge-testmods` | the Forge test mods, with their runs and checks |
| `hook-soundness` | `hook-soundness` | a build check: hooks that name a class their side lacks, fields that nothing fills |

Worktrees of merged branches are removed, the branches stay. `fix-cache`, `hooks-clash`, `hooks-joined` and `hooks-load` have commits
that were taken over in another form and never merged as they are.

The main checkout has the old code of phase 2. Don't edit or judge anything there. `main` has only the first commits. The way in:
`main` takes `dev/phase-3`, then the shared code of phase 4; `forge/` goes to `legacy`.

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
`scripts/build.sh 1.20.1` generates everything for Forge 47.4.32 from the published files. The five areas of the runtime library are
merged. A server with the test mod starts and generates its world; its checks have not all passed yet, and no client has run.

## Known gaps
What a player meets is in [`docs/LIMITS.md`](../../docs/LIMITS.md). Besides:
- Some members of NeoForge's need code of the game's and aren't generated (`vanilla-code`); a mod that uses one is told. Constructors of
  the bow and crossbow goals, `MobEffect` with a function, `EntityFluidInteraction` with a fluid type (26.3) are among them.
- A library that runs out of time in its check costs 15 seconds at every launch. Not tried with a real jar.
- A sleep that the game refused and a mod allows runs `startSleepInBed` twice.
- The cost of the hooks that always load, and of the clash and library checks with many mods, isn't measured.

## Unverified
- `.github/workflows/check.yml` has never run on GitHub.
- Windows, a disk that is really full, and a launcher that swaps a library.

## Traps
- `*-client` runs need the world that their server run leaves.
- A mod that only calls one of NeoForge's methods loads no hook for it; one that overrides it does. A check of a hook needs the second.
- `scripts/heavy.sh` locks per worktree: never run heavy jobs in two worktrees at once.
- The disk is short of space: a corpus pass leaves about 10 GB a version in `run/`. Delete it once the results are committed.
- On a busy Mac a client falls behind its server. The harness and the probe count the world's ticks and drawn frames, so a check that
  goes by time alone will fail now and then.
- `HostileModTest manyConfigsOfTheSameMixinsEnd` can time out when the Mac is overloaded.
- "Method overwrite conflict" warnings in the log are expected.
- A client stuck while joining means that the task `fabricated-fml:neoforge_channels` never completed.
- `ci/corpus.py pin` answers from its own cache; `--fresh` asks Modrinth again. The jars are in `.cache/mods` of the worktrees
  `agent-a8bad65fdf13fe9be` and `wf_91e47484-d3a-1`.
- Corpus runs write into `ci/corpus/results/`: take the files over and commit them before the next merge.
