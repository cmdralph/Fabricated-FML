# Progress: main session

**Phase 3 is under way** (23 December 2026). Phases 0, 1 and 2 are finished. Everything is local; nothing is pushed.

## Where things are

| Branch | Worktree | What it holds |
|---|---|---|
| `hooks-needs` | `hooks-needs` | the newest state; work goes on here |
| `p3-hooks` | `wf_91e47484-d3a-1` | builds and game runs; fast-forwarded to `hooks-needs` when no job runs there |
| `dev/phase-3` | `agent-a8bad65fdf13fe9be` | gets `p3-hooks` once every run passes |

The main checkout has the old code of phase 2. Don't edit or judge anything there.

## Done in phase 3
- NeoForge's changes inside the game's methods are generated at build time (decision 0008): `tools/patches`, `tools/seams`,
  `core/patch`. Rules for clashes with Fabric API are in `neoforge/hooks.rules`; members written by hand in `neoforge/by-hand.txt`.
- A hook loads only when an installed mod needs it. One that a Fabric mod's mixin can't live with stays the game's, with all that
  relies on it, and the report says so.
- Mods in other languages, enum constants, libraries with mixins, library checks.
- Each corpus mod has a check of what it does (`ci/corpus-checks.tsv`), where one is possible.
- NeoForge itself was run on the corpus on all four versions, with the probe (`ci/corpus/probe/<version>/`).

## State of the game runs
Run on 23 December:
- 26.3 and 26.4.1: all 19 runs of `scripts/boot.sh` pass with everything in, those of NeoForge itself included.
- 26.1.2 and 26.2: all 19 passed before the hooks for a mod's own `getType()`, the answer to mods that ask for NeoForge's class loader
  (`TypeChecks`) and the fix for removed particles.

Unit tests of the shared code (938 core, 36 loader-bridge, 280 tools) and of `ci/` (145) pass. `HookCheck` finds no clash with Fabric API
on any version.

## The corpus
Exit criterion: 80 % of the 50 mods pass on server and client on each version.

| | 26.1.2 | 26.2 | 26.3 | 26.4.1 |
|---|---|---|---|---|
| Pass both sides on NeoForge itself | 31, to repeat | 38, to repeat | 44 | 40 |
| Pass both sides on ours | not run | not run | **43** | **43** |

NeoForge's numbers on 26.1.2 and 26.2 are from before some mods had a check, so they are too low. On 26.4.1 three more run there without a
check that can say so, all three client mods on a server.

- 26.3: the only mod that works on NeoForge and not on ours is LibX, whose class processors aren't supported. The other six fail or are off
  on both: ArPhEx, FastQuit, MaFgLib, Photon Editor, Tweakerge, Sophisticated Backpacks Create Integration.
- 26.4.1: none works on NeoForge on both sides and not on ours. AnvilCraft's server does: a library it bundles needs NeoForge's launcher.
  Off or failing on both: Drippy Loading Screen, FastQuit, Guard Villagers, Kotlin Lang Forge, Starcatcher, TofuCraft Reload.

## Next
1. The corpus with `--probe` on ours on 26.2 and 26.1.2, in halves (`--part 1/2`); 25 minutes each half.
2. Before that, record again on NeoForge (`ci/corpus_run.py <version> <mods> --on platform --probe`), as the probe changed: sophisticated-storage,
   sophisticated-backpacks, security-craft, and what `ci/corpus/results/<version>-platform.json` calls unchecked; 26.1.2 the-bumblezone too;
   26.2 fantasy-furniture.
3. All 19 runs on 26.1.2 and 26.2 once more.
4. `scripts/api-check.sh`, `scripts/seams.sh`; measure the first and the cached launch.
5. Merge into `dev/phase-3`, and one review of the whole.

## Known gaps
What a player meets is in [`docs/LIMITS.md`](../../docs/LIMITS.md). Besides:
- Some members of NeoForge's need code of the game's and aren't generated (`vanilla-code`); a mod that uses one is told. Constructors of
  the bow and crossbow goals, `MobEffect` with a function, `EntityFluidInteraction` with a fluid type (26.3) are among them.
- A library that runs out of time in its check costs 15 seconds at every launch. Not tried with a real jar.
- A sleep that the game refused and a mod allows runs `startSleepInBed` twice.
- The cost of the hooks that always load, and of the clash and library checks with many mods, isn't measured.
- Phase 5 asks for 0.3 s for a cached launch with 100 mods. Last measured, on an old build: 0.7 to 1.3 s for 61 jars.

## Unverified
- `.github/workflows/check.yml` has never run on GitHub.
- 1.20.1 was only link-checked, against Java 25's classes.
- Windows, a disk that is really full, and a launcher that swaps a library.

## Traps
- `*-client` runs need the world that their server run leaves.
- A mod that only calls one of NeoForge's methods loads no hook for it; one that overrides it does. A check of a hook needs the second.
- `scripts/heavy.sh` locks per worktree: never run heavy jobs in two worktrees at once.
- `HostileModTest manyConfigsOfTheSameMixinsEnd` can time out when the Mac is overloaded.
- "Method overwrite conflict" warnings in the log are expected.
- A client stuck while joining means that the task `fabricated-fml:neoforge_channels` never completed.
- `ci/corpus.py pin` answers from its own cache; `--fresh` asks Modrinth again. The jars are in `.cache/mods` of the worktrees
  `agent-a8bad65fdf13fe9be` and `wf_91e47484-d3a-1`.
