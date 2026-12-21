# Fabricated-FML

A Fabric mod that runs unmodified NeoForge and Forge mods on a normal Fabric install. Twin of
[Fabricated](https://github.com/cmdralph/Fabricated). GPL-3.0, mod id `fabricated-fml`, package
`io.github.cmdralph.fabricatedfml`. The full brief is [`docs/KICKOFF.md`](docs/KICKOFF.md): goal, targets, numbered
architecture points, phases and exit criteria. Where this file and the brief differ, the brief wins.

**Start every session:** read this file and `work/progress/<session>.md`, then check `git status` and the last test
result. Trust those over memory.

## Targets

| Target | Minecraft | Mods | Java | Branch |
|---|---|---|---|---|
| Modern | 26.1.2, 26.2, 26.3, 26.4.1 (beta) | NeoForge, Mojang names | 25 | `main` |
| Legacy | 1.20.1 | Forge 47, SRG → Intermediary | 17 | `legacy` |

Exact pins (Minecraft, Loader, Fabric API, NeoForge, Forge): [`ci/versions.json`](ci/versions.json). Develop on 26.3; a phase
ends only when its criteria hold on all four 26.x versions.

## Rules

- **Verify, never assume.** Read a class, method or behaviour in the source for that exact version before using it. Mark
  anything unchecked `UNVERIFIED`. Reference sources are cloned in `.refs/` (ignored by git; `scripts/refs.sh` fetches them).
- Fix causes generically. No stubs, TODOs, dead code, per-mod patches or classes over about 800 lines. An unsupported
  feature is reported to the player, not faked.
- Translation works on bytes only: never load or run mod code, write to an input jar, or use the network.
- Fabric Loader internals are touched in `loader-bridge` only. Shared modules (`core`, `loader-bridge`) are Java 17 and
  name no Minecraft or platform types.
- No per-call wrappers, hot-path reflection, or allocation in per-tick, per-block or per-quad code.
- Never report `neoforge` or `forge` as loaded to Fabric mods.
- Study Kilt, Twill, KnitLoader, Porting Lib, Patchwork and Sinytra only; copy nothing. Copied NeoForge, FML, Bus, Forge
  (LGPL-2.1, converted to GPL-3.0) and Fabricated code is listed in `NOTICE` with source and commit.
- Never commit Minecraft code, Mojang's mapping file or third-party mod jars.
- Every fix starts with a test that fails without it. Never weaken a check to make it pass. Say what was not run.
- Loading is not working: each mod check proves something the mod does. A failure that also happens on real NeoForge
  isn't ours.
- Conventional Commits, one concern each. No session links, tool attribution or "the owner decided" notes anywhere.
- Work on branches. One pull request per task, squash-merged when green. Shared code lands on `main` first.

## Needs approval

GitHub repo creation or settings, pushes, releases, tags, uploads; deleting branches, unmerged worktrees or worlds; force-pushing;
changing the goal, targets, non-goals or a numbered architecture point; a runtime dependency other than Fabric API; any
patch for one specific mod. Ask in one short message with a recommendation, and carry on with other work.

## Working on this Mac (16 GB, 10 cores)

- One heavy job (Minecraft-dependent Gradle task or game launch) per session at a time, always through `scripts/heavy.sh`.
  Only the main session runs heavy jobs, merges, and edits shared code.
- JDKs are Homebrew's `openjdk@17`, `@21`, `@25`, not on the PATH. The scripts set them.
- bash is 3.2, python3 is 3.9 with the standard library only.
- Subagents get their files, exit criteria and what not to touch, and work in their own worktree when they edit.
- Before merging anything risky (class loading, cache, archive safety, world guard), have a subagent that didn't write it try
  to break it.
