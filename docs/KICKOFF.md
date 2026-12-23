# Fabricated-FML: kickoff

Hey claude! You are building **Fabricated-FML** from an empty repo. It runs unmodified Forge and NeoForge mods on Fabric. It is the twin of [Fabricated](https://github.com/cmdralph/Fabricated), which runs Fabric mods on NeoForge/Forge, and must match its quality.

Start with Phase 0 and work through Phase 1 without waiting. **Stop once, at the end of Phase 1, for my approval.** After that, continue from phase to phase and stop only for the approvals listed below.

## Goal

A player drops one jar, Fabric API and their Forge/NeoForge mods into `mods/` on a normal Fabric install, client or server, and plays. Mods proven broken are disabled before launch, with a reason a player can understand.

| Target | Minecraft | Mods | Java | Branch |
|---|---|---|---|---|
| Modern | 26.1.2, 26.2, 26.3, 26.4 (its latest hotfix) | NeoForge, Mojang names, no remapping | 25 | `main` |
| Legacy | 1.20.1 only | Forge 47, SRG names → Intermediary | 17 | `legacy` |

Modern comes first. All four 26.x versions are equal: develop on 26.3, but no phase ends until its criteria hold on all four. Label 26.4 beta while NeoForge's own 26.4 line has no stable tag.

**Non-goals:** other Minecraft versions, Quilt, hybrid servers, replacing Knot, downloading anything at runtime, and running a mod built for a different Minecraft version.

**License:** GPL-3.0. Mod id `fabricated-fml`, package `io.github.cmdralph.fabricatedfml`.

## Verified facts

Read from source on 2026-12-21; nothing was run. Re-check a fact at your pinned version before relying on it, and record changes in `docs/RESEARCH.md`.

**Fabric Loader** ([0.20.1, `cb9523b`](https://github.com/FabricMC/fabric-loader/tree/cb9523b))
- `Knot.init` runs in this order: discover and resolve mods → `freeze()` (add mods to the class path, create language adapters, register entrypoints) → load class tweakers → start Mixin → unlock the game class path → `preLaunch`. The adapter-before-entrypoints order is the same in 0.14.21, 0.15.11, 0.16.14, 0.17.3, 0.18.4, 0.19.5 and 0.20.1.
- So a drop-in jar's earliest code is a `LanguageAdapter` constructor. Mods present in `FabricLoaderImpl.mods` before it returns should get entrypoints, class tweakers and mixin configs from Loader itself.
- Loader is iterating `mods` at that moment, so adding to that list would throw `ConcurrentModificationException`. The field isn't final: replace the list. Also update `modMap`, and call `addToClassPath` yourself.
- Dependency resolution has already finished. Resolve translated mods yourself; Fabric mods can't declare hard dependencies on them.
- Game classes can't be loaded yet, but their bytes can be read through the built-in `minecraft` mod container.
- A custom `GameProvider` is not an option: Loader tries its embedded one first and uses it when it finds the game.
- Jars without `fabric.mod.json` are ignored with a warning, not an error.
- Class tweakers widen access and inject interfaces at runtime, but only in Minecraft's own packages. Every interface target in all four NeoForge lines is inside them. Loader 0.18.0 was the first to bundle them; find the oldest version that injects at runtime and make it our minimum.
- Loader sets a mod's Mixin behaviour level from its `fabricloader` dependency, and the oldest level if there is none. NeoForge uses `behaviorVersion` or its own default. Generated metadata must reproduce NeoForge's level.

**Fabric API** ([26.3, `d70742f`](https://github.com/FabricMC/fabric/tree/d70742f)): `fabric-registry-sync-v0` delays the registry freeze until after `main` and `client` entrypoints, so NeoForge's registration can run inside ours.

**NeoForge and Forge.** Mods compile against a patched Minecraft:

| Source | Patched files | Places |
|---|--:|--:|
| [NeoForge 26.1.x `86fc2f8`](https://github.com/neoforged/NeoForge/tree/86fc2f8) | 831 | 2,287 |
| [NeoForge 26.2.x `b6c967a`](https://github.com/neoforged/NeoForge/tree/b6c967a) | 850 | 2,305 |
| [NeoForge 26.3.x `4dfee60`](https://github.com/neoforged/NeoForge/tree/4dfee60) | 850 | 2,262 |
| [NeoForge 26.4.x `b3a7868`](https://github.com/neoforged/NeoForge/tree/b3a7868) | 768 | 2,157 |
| [Forge 1.20.1 `ff5a886`](https://github.com/MinecraftForge/MinecraftForge/tree/ff5a886) | 662 | 1,938 |

- NeoForge 26.4 injects interfaces into 160 classes (`injected-interfaces.json`). Mods both call and override those methods.
- NeoForge 26.x uses Fabric's Mixin fork. Forge 1.20.1 uses upstream Mixin 0.8.5.
- NeoForge loads mods in this order: construct → new registries → `RegisterEvent`s → configs → setup events. On a client, everything up to configs finishes before `Minecraft` exists; on Fabric, `main` runs inside its constructor.
- Forge 1.20.1 mods may ship JavaScript coremods, which edit classes at launch.

**Prior art**
- [Kilt](https://github.com/KiltMC/Kilt) (LGPL-2.1) covers 1.20.1 and 1.21.1. [Its page](https://modrinth.com/mod/kilt) says 1.20.1 reached end of life on 2026-11-08 and 26.1.x is in progress. It re-creates the patches as hundreds of hand-written mixins.
- [Twill](https://github.com/KiltMC/Twill) (LGPL-2.1) runs NeoForge's loader, without its API, on 26.1 to 26.4.
- [KnitLoader](https://github.com/KiltMC/KnitLoader) (MIT) and [AsmFabricLoader](https://github.com/florianreuth/AsmFabricLoader) (Apache-2.0) use the language adapter entry, so it is known to work in some form.

## Architecture

```
mods/*.jar → safety checks → metadata, nested jars → dependency resolution
  → translate (cached) → verify → hand to Fabric Loader → runtime library → report
```

1. **Entry:** the language adapter above. If it fails, try `fabric.addMods` through a small launch wrapper, and report that at the Phase 1 stop.
2. **Translate ahead of time, on bytes only.** Never load or run mod code, write to an input jar, or use the network.
3. **Loader-added members, in order of preference:**
   1. Inject the interface with a class tweaker, leaving the mod's calls and overrides alone.
   2. Add the missing member to the Minecraft class.
   3. Rewrite the call, only where neither works (changed constructors or signatures). Never break a mod's override.
4. **Seams.** A *seam* is one hook family that makes Minecraft behave as NeoForge/Forge patches it. Hooks are generated at build time from the platform's patches and hold none of Minecraft's code. Only where one clashes with Fabric API is it written by hand; such a seam is self-contained: its own package, mixin config, coverage entry and test. A hook loads only when an installed mod needs it, directly or through the platform API. Members the platform adds to Minecraft are generated and load together whenever a translated mod is installed, since the platform's own classes need them.
5. **Coverage is generated, not guessed.** Compare vanilla and platform-patched bytecode at build time to list every difference. Run the platform's own API jar through our translator too: whatever fails to link is missing work. Rank seams by how many corpus mods reach them.
6. **Runtime library:** NeoForge's and Forge's own API code, adapted. Bridge to Fabric API where both have the same system (networking, attachments, lookups, resource loading). No per-call wrappers, hot-path reflection, or allocation in per-tick, per-block or per-quad code.
7. **Access transformers** become class tweakers: expand wildcards against the real class, map `protected` to `public`, and drop directives that only add `final`. Apply the platform's own transformers as well as the mods'.
8. **Verification has three results:** *broken* (proven: disable the mod and its dependents), *unproven* (load, with a warning), *passed*. Check links and mixin targets. Never claim to isolate a mod after its code has run.
9. **Cache key:** input jar, translator build, seam set, Minecraft, Loader, Fabric API, platform API and Mixin versions, side, mapping table, relevant config, and the hash of every other mod's class that was read. Hash-check entries before use.
10. **Duplicates:** if a mod has both a Fabric and a NeoForge/Forge build, or one jar supports both loaders, the Fabric side wins. Mods that need the other build are checked against the Fabric one. Translated mods see the installed Fabric mods in the platform's mod list.
11. **Never report `neoforge` or `forge` as loaded to Fabric mods.** Many use that to switch to loader-specific code.
12. **World guard:** record in each world which translated mods it used. If one is now missing or disabled, the client shows a warning before opening the world, and a dedicated server refuses to start until the config confirms it.
13. **Coremods and mod-supplied class processors:** disable the mod with a reason, and count how many corpus mods are affected before proposing support.
14. **1.20.1 mappings:** build an SRG → Intermediary table from MCPConfig and Intermediary, and ship it. From Mojang's mappings, include class names only: no member names and never the original file.
15. **Fabric Loader internals are touched in one module only** (`loader-bridge`). Everything else uses public API.

**Shared (Java 17, no Minecraft or platform types):** archive safety, metadata model, dependency resolution, cache, config, report, link checker, mixin checker, access transformer conversion, seam selection, `loader-bridge`.
**Per target:** names, platform API, events, capabilities or attachments, networking, lifecycle, seams.
Share code only when both targets really use it.

## Reuse and licensing

- **Fabricated (GPL-3.0, mine):** copy once from `ae0d297` and record the commit and path of each file. `archive`, `json`, `cache` and `config` stand almost alone. `report`, `bytecode` and `remap` also depend on `mixin`, so take what is needed, not whole packages. From `mixin`, take the checking rules and their tests; its repairs target platform-patched code, and `MixinPreflight` is near 4,000 lines, so rebuild it as small classes. Adapt `ci/runs.tsv`, `ci/checks.tsv` and `check-log.py`; the client script assumes Linux and Xvfb.
- **NeoForge, FancyModLoader, NeoForge's Bus, Forge (LGPL-2.1):** may be copied. Convert each copy to GPL-3.0 under LGPL section 3, keep its copyright lines, and list its source and commit in `NOTICE`.
- **Kilt, Twill, KnitLoader, Porting Lib, Patchwork, Sinytra projects:** study only, copy nothing.
- Never commit or ship Minecraft code, Mojang's mapping file or third-party mod jars. Before copying anything not listed here, check its license and record it.

## Phases

**0. Foundation.** Repo, build, rules, and a harness that boots plain Fabric servers and clients and checks their logs.
*Exit:* one command per version boots a server and a client on all four 26.x versions and 1.20.1 on this Mac, and a deliberately failing check fails the run.

**1. Prototype: prove the two riskiest assumptions,** the entry route and linking against unpatched Minecraft.
Build a test mod with NeoForge's own toolchain, and use its jar unchanged. It registers a block and an item, overrides an injected-interface method that Minecraft must call, listens to one game event, and has an access transformer and a mixin.
*Exit:*
- Installed as a player would, it passes every check on a server and in a client world on all four 26.x versions.
- One published NeoForge-only mod, unmodified, loads and does its main job on 26.3.
- A second launch translates nothing. A deliberately broken mod is disabled with the right reason, and the game still starts.
- NeoForge's API jar (each 26.x version) and Forge 47's, after remapping, have been through the link checker, and the unresolved references are counted and grouped. No 1.20.1 launch is needed yet.

**Then stop.** Report in one page: what works, the evidence, the coverage numbers, what surprised you, and any design change you recommend.

**2. Core.** The full pipeline: safety limits, nested jars, resolution, cache, verification, report, world guard, coverage list, seam selection.
*Exit:* malicious-jar tests pass; translating twice gives identical bytes; changing any cache key part causes a retranslation; the corpus is pinned and every seam ranked.

**3. Modern.** Implement seams in ranked order.
*Exit, on each 26.x version:* at least 80% of the modern corpus passes on server and client, every other mod is disabled with a correct reason or listed as a known limit, and no mod marked *passed* crashes the game.

**4. Legacy.** The 1.20.1 backend, on `legacy`. May run beside Phase 3.
*Exit:* the Phase 3 bar on the legacy corpus.

**5. Alpha.** Mixed packs with popular Fabric mods (Sodium, Iris and Lithium included), player docs, release candidate.
*Exit:* mixed packs run on every version; a cached launch with 100 mods adds under 300 ms; seams no mod needs cost nothing per tick. Then ask me to approve the release.

## Testing

- **Corpus:** for each target, the 50 most-downloaded mods with no Fabric build for that version, plus their dependencies. Check each project's version list: Modrinth's search filter for this let mods with Fabric builds through. Pin the version ID and SHA-512. If a 26.x version has fewer than 50, use them all and say so. Add difficult mods as you find them.
- **Use the real platform as the reference.** Run the same jars and checks on real NeoForge/Forge. A failure that also happens there isn't ours.
- **Loading is not working.** Each corpus mod needs at least one check of what it does: content registered, event fired, screen opened, data saved and reloaded.
- **Test the oldest and newest supported Fabric Loader and Fabric API builds,** not only the pinned ones. Fabricated shipped two game-stopping bugs by skipping this.
- Every fix starts with a test that fails without it. Say what you did not run. Never weaken a check to make it pass.
- Headless clients that draw nothing can't prove rendering: use a real window and look at screenshots.

## Working rules

- **Verify, never assume.** Read a class, method or behaviour in the source for that exact version before using it. Mark anything unchecked `UNVERIFIED`.
- Fix causes generically. No stubs, TODOs, dead code or classes over about 800 lines. An unsupported feature is reported to the player, not faked.
- Conventional Commits, one concern each. No session links, tool attribution or "the owner decided" notes in code, docs, commits or pull requests.
- Work on branches. Once the repo is on GitHub, open one pull request per task and squash-merge it when green. Shared code lands on `main` first and reaches `legacy` through a sync pull request, never by copying.
- Test locally first. GitHub Actions run on pull requests only: unit tests plus one boot per touched version. Run the full matrix by hand before a release.

### Sessions, subagents and worktrees

- This Mac runs up to three sessions. After Phase 1 use `core`, `modern` and `legacy`, each in its own worktree and branch.
- **One heavy job per session at a time**, subagents included: any Minecraft-dependent Gradle task or game launch. Route them all through `scripts/heavy.sh`, which takes a per-session lock, recovers stale locks and stops only processes it started.
- Use subagents for research, independent seams, test writing and review. Give each its files, exit criteria and what not to touch. A subagent that edits works in its own worktree; check it was cut from the right branch, since the default is the repo's default branch.
- Only the main session runs heavy jobs, merges, and edits shared code. One shared-code change at a time across sessions, tested on both targets once both exist.
- Before merging anything risky (class loading, cache, archive safety, world guard), have a subagent that didn't write it try to break it.

### Files that survive a lost session

- `CLAUDE.md` (root, under 150 lines): these rules, the commands, and a map of the docs. It loads automatically, so keep it current.
- `docs/ARCHITECTURE.md`, `docs/RESEARCH.md` (facts with source and commit) and `docs/findings/<id>.md` (one per bug: cause, why tests missed it, fix, proof).
- `work/progress/<session>.md`: done, in progress, next command, blockers. Update it before every heavy job and at every commit.
- `work/decisions/<nnnn>-<title>.md`: the choice, the evidence, what was rejected.
- Generate the coverage and compatibility tables from data; never edit them by hand.

Start every session by reading `CLAUDE.md` and your progress file, then checking `git status` and the last test result. Trust those over your memory.

## Needs my approval

Ask in one short message, with your recommendation, and carry on with work that doesn't depend on the answer.

- Creating the GitHub repo or changing its visibility or settings; any release, tag or upload to Modrinth or CurseForge.
- Deleting branches, worktrees with unmerged work, worlds or anything outside this project; force-pushing or rewriting pushed history. Build output and caches are fine to delete.
- Changing the goal, targets, non-goals or a numbered architecture point; adding a runtime dependency other than Fabric API; any patch for one specific mod.

Put matching `ask` rules in `.claude/settings.json`. They are a safety net, not a replacement for asking.

## Begin

1. Read this file fully, then Fabricated's `docs/claude.md`, `docs/ARCHITECTURE.md` and `docs/RESEARCH.md`.
2. Set up the local git repo, save this file as `docs/KICKOFF.md`, and write `CLAUDE.md` and your progress file.
3. Re-check the Fabric Loader facts, then start Phase 0.

Thanks a lot!
