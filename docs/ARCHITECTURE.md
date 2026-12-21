# Architecture

How the pieces fit. The numbered architecture points are in [`KICKOFF.md`](KICKOFF.md), facts with their sources in
[`RESEARCH.md`](RESEARCH.md), choices and what was rejected in [`work/decisions/`](../work/decisions).

## Modules
| Module | Java | Knows | Job |
|---|---|---|---|
| `core` | 17 | nothing about Minecraft or a platform | archive safety, metadata, resolution, access transformers, link and mixin checks, cache, report |
| `loader-bridge` | 17 | Fabric Loader's internals, only here | the entry, the launch, handing mods to Fabric Loader |
| `neoforge/<version>` | 25 | one Minecraft and NeoForge version | the jar players install, and the runtime library in it |
| `tools` | 25 | build time only | coverage of NeoForge's patches, and what is generated from them |
| `testmods`, `harness`, `ci` | 25, Python | | the proof |

`core` learns its platform from `fabricated-fml/platform.json` in the jar.

## A launch
1. Fabric Loader has resolved its mods and creates language adapters. Ours, `EntryAdapter`, runs `Launch`.
2. `Discovery` reads the jars in `mods/` that have NeoForge metadata and no `fabric.mod.json`, and the jars in them. With none,
   nothing else happens.
3. `Resolver` picks versions, orders the mods and leaves out what lacks something.
4. `Translator` turns each access transformer into a class tweaker in a small jar beside the untouched one, and `Verifier` checks
   links and mixins against everything that will run. A mod that would certainly fail is left out, and what needs it; then step 3
   again. Doubts only go into the report.
5. The runtime library, the mods and the seams they need go to Fabric Loader as ordinary Fabric mods: entrypoints, class tweakers
   and mixins are its job from here. The report is written.
6. Our `main` entrypoint runs NeoForge's own loading (`CommonModLoader`): construction, registries, registration, configs. The
   setup events follow once Fabric has frozen the registries.

## The runtime library
Added only when a NeoForge mod is there. It holds NeoForge's published classes, unchanged but for what
[`neoforge/runtime.rules`](../neoforge/runtime.rules) drops or redirects, and ours. What NeoForge patches into Minecraft arrives by
- **class tweaker**: access and injected interfaces, generated from NeoForge's own files;
- **member mixins**: whole methods and fields NeoForge adds, generated from its patched classes;
- **shapes**: superclass changes, made by a mixin config plugin (`ShapePlugin`) from the table the checks use too;
- **seams**: hand-written mixins that call NeoForge's hooks. Each names the triggers that need it and is left out otherwise.

## The cache
`.fabricated-fml/cache/` in the game folder. An entry's key covers the jar, this build, all versions, the settings, the side and every
mod's access transformers. The entry lists the classes of other mods it looked at with their hashes. Any difference redoes it.

## Building
`scripts/build.sh <version>` fetches the pinned game and NeoForge, generates `.cache/generated/<version>`, then runs Gradle. The
result is in `neoforge/<version>/build/libs/`. `scripts/boot.sh <version> <run>` proves it in the game ([`ci/runs.tsv`](../ci/runs.tsv)).
