# Plan: the build and the tests' ground for Forge 1.20.1

Design only. Nothing was built or launched. `tools/`, `ci/` and `core/` paths are short for their sources.

## Result

- `forge/forge.gradle` follows `neoforge.gradle` task for task. Only the two name changes are new.
- Loom remaps the stubs and Forge's jars to Mojang names, we compile, Loom remaps our classes back to Intermediary.
- `scripts/build.sh 1.20.1` gets the steps 26.x has. The programs need few changes; `hookseams` needs the most.
- Test mods are built by ModDevGradle's `legacyforge` plugin, which is in the plugin jar `testmods` already uses.

## (a) The Gradle project

`forge/1.20.1/build.gradle` applies `fabric-loom-remap` and `../forge.gradle`, as `harness/1.20.1` does. `settings.gradle` includes
`<platform>:<version>` when that folder exists, one line for both platforms. `main` and `runtime` source sets as on NeoForge,
Java 17, `mappings loom.officialMojangMappings()`. Sources in `forge/src/{main,runtime}`.

### Compiling the runtime library

| Step | Task | Output |
|---|---|---|
| stubs | `compileStubs` (tools), game = `games/client.jar`, `server.jar` | stubs, Intermediary |
| Forge API | jar of `games/forge/client/*` and the published jars that did not change | Intermediary |
| to Mojang | two Loom `RemapJarTask`s, `sourceNamespace=intermediary`, `targetNamespace=named` | compile jars |
| compile | `runtime`, with the two jars ahead of Loom's game | Mojang names |
| back | `RemapJarTask` named to Intermediary, `useMixinAP=false`, then unpacked | what `RuntimeJar` takes |

- `RemapJarTask` has input, class path and both namespaces as properties (javap, Loom 1.20.2). Both directions are untried.
- Stubs carry everything, so no `loom.accessWidenerPath`. `CompileStubs` gets the tweaker and `shapes.json`: it opens the named
  members, adds the injected interfaces and superclasses (signatures from `patched.jar`), and stubs every class they name.
  Today it gets those from Loom's jar. Entity, ItemStack, Level and BlockEntity get a new superclass (generated listing).
- Our mixins: Loom's `useLegacyMixinAp` is false by default (javap `MixinExtensionApiImpl`), so tiny-remapper rewrites the
  annotations and there is no refmap. `HookCheck`, `RuntimeJar` and `DefaultClashes` read annotations, so they keep working.
- Mixins give a descriptor wherever Forge adds an overload of the same name.
- The mod jar (`main`) goes through Loom's ordinary `remapJar`. It carries `fabricated-fml/names.txt` and `runtime.jar` as
  resources. `guardedClasses` looks for `net/minecraftforge/`.

### The runtime jar

`RuntimeJar` takes: our remapped classes, `forge/runtime.rules`, the generated recipes and classes, and the jars below.
Forge's renamed jars are byte for byte the same for both sides (compared: 42, 126 and 1,169 classes). `games` must fail if that
changes. `build.sh` writes the list of jars to `pieces`; which jars and libraries are in it is the loader area's choice.
Ours win over a published class of the same name (`RuntimeJar.merge`), so a replacement class needs no rule.

### The programs

| Program | Tied to NeoForge or 26.x | Change |
|---|---|---|
| `RuntimeJar` | `WrittenConstructors.PACKAGE` is `.../neoforge/written/` | any `fabricatedfml/*/written/`. `OurAccess` writes `official` but drops that line, so no change |
| | needs `fabricated-fml.extensions.mixins.json` | forge has the same file |
| `CompileStubs` | relies on Loom's processed game | the two options above |
| `HookCheck` | message names `neoforge/hooks.rules` | name from an argument. Game class path = plain games plus Fabric API's modules unremapped, from their own configuration. Its mixins use refmaps (57 in the 0.92.13 jar); `MixinProbe` reads them |
| `DefaultClashes` | expects interfaces already in the game jar | also read `inject-interface` from the library's tweaker (`ClassTweaks.interfacesOf`) |
| `LostCalls` | `PLATFORM = "net/neoforged/"`, messages | package from `PlatformKind.code`; `forge/lost.txt`, `forge/hooks.rules` |
| `MovedCalls` | none | give it the renamed universal jar |
| `PlatformTables` | enum and metadata names | none needed: no Forge enum matches, so the enum table is empty, and the universal jar bundles nothing |
| `ownseams`, `hookseams` | see below | |
| `api` | `api_check.py` checks our runtime jar for NeoForge only | add it for Forge. It must find no unresolved reference from `io/github/cmdralph`: this catches a wrong remap before a launch |

`hookseams` knows NeoForge by name: `Game.PLATFORM` and `EXTENSION` (Forge's are `.../extensions/IForge*`), `Facts` (API, bus,
`IModBusEvent`, config spec), `HookTriggers` (network packages, `NeoForgeMod` fields, biome getters), `HookSeams.EXTENSIBLE`,
`Names.API`, the bus prefix in `PlatformsOwn`, `Feeds`, `Walk`, `Reach`, `Grouping`, `Needs`, and the `DataFiles` list.
- Put these into one record in the `seams` package with a NeoForge and a Forge value, picked by `--kind`.
- For Forge the "asked" getters come from `FieldGetters` as in `Platform` (`changedAhead`). `LaunchChanges` finds nothing.
- `DataFiles` needs a Forge list. It matters: of 58 pinned jars 20 use data conditions, 15 biome modifiers, 14 Forge
  ingredients, 14 model loaders, 10 loot modifiers. Until it is complete, runs use `allHooks`.

## (b) `scripts/build.sh 1.20.1`

After `names` and `games`, under one stamp (tool jars, inputs, `forge/by-hand.txt`, `forge/hooks.rules`, the script):
`tweaks`, `members`, `hooks` (arguments as in the generators' trial runs), `hookseams --needs`, `PlatformTables`, `MovedCalls`,
and `pieces`. The Gradle part runs only when `forge/<version>/` exists, so `main` stops after generating, as now.
`--platform` for `hookseams` is every Forge jar: the renamed one where there is one, else the published one.

### Names of the classes patches nest in game classes

The patched client has 8 classes the plain one lacks: 2 named (`Entity$FluidCalcs`,
`BiomeSpecialEffects$GrassColorModifier$ColorModifier`) and 6 anonymous. No pinned mod names the 2, nor does the universal jar.
`patched.jar` still has them under Mojang's names while the recipes use Intermediary's.
- `names` gets `--srg` and `--patched` and writes a `c` row for each named one (and `x` for a client class), after the proof,
  which only covers classes the plain game has. Mods, Forge's jars and `patched.jar` then agree through the one table.
- Move the rest of `ForgeGame.prepare` (anonymous names, lambdas) into `games`, so `patched.jar` is the prepared game and
  `PlatformTables`, `MovedCalls`, `hookseams` and `LostCalls` read the same names as `members` and `hooks`.

### Patches

`inputs.py` takes them from `forge-1.20.1-47.4.32-userdev.jar` with a pinned SHA-1, through the function that unpacks
NeoForge's (it already refuses a path outside its folder). `.refs` is no longer built from. Compare the two once.

## (c) Test mods and the harness

`testmods/settings.gradle` includes `1.20.1`; its build applies `net.neoforged.moddev.legacyforge` and `forge-mods.gradle`
(version `47.4.32`, `reobfuscate` per jar, `mixin { add; config }`, the AT in SRG names). Sources are in
`testmods/forge-src/<mod id>`. No Java is shared with 26.x: the packages, registration, events, ids and stacks differ.
Shared are the mod ids and the `[mod] PASS <check>` lines, so one check row can cover both.

Order: `ffmltest`, the three `ffmlbroken_*`, `ffmlplain`, `ffmlon_fabric`, `ffmllang` + `ffmlin_lang`, `ffmlprobe`,
`ffmlevery`. `ffmltest` has a mixin with a refmap, an SRG access transformer, a coremod-touched getter, a biome and a loot
modifier, a `SimpleChannel` and a capability.

| File | Change |
|---|---|
| `ci/runs.tsv` | `{platform}` for `neoforge/{mc}` in mod patterns; add `1.20.1` to the rows as each mod exists |
| `ci/checks.tsv` | rows with no Forge counterpart get `* !1.20.1`; Forge-only rows name `1.20.1` |
| `ci/smoke.py` | fill `{platform}` from `versions.json`; `build_command` follows it |
| `ci/game.py` | for Forge copy the vanilla jar to `versions/<id>/<id>.jar`: the profile's `ignoreList` skips `${version_name}.jar`, not `client.jar` |
| `ci/corpus_run.py` | `OURS`; `namespaces` and `speak` read `platform.json`'s `metadata`; record `probe/1.20.1` on real Forge first |
| `ci/pack_run.py` | `NO_WARNINGS` names Forge's client config |
| `ci/touched.py` | Forge versions too, when their folder exists |
| `ci/corpus-needs.tsv` | `taczaddon` needs `tacz`; settle the Biomes O' Plenty build |
| `harness/harness.gradle` | build `net` where a version has `net` sources; `harness/1.20.1/net` for 1.20.1's networking |
| `ci/versions.json` | `loader_min` for 1.20.1 (loader area) |

Real Forge is the reference on both sides. `platform_server` already reads the installer's `unix_args.txt`.

## (d) Branches

Local `main` and `origin/main` hold 3 README commits. All 26.x work is on `dev/phase-3`, and `legacy-shared` is ahead of it.
So first `main` takes `dev/phase-3` (a fast-forward; the push needs approval). Then:

| To `main` | Only on `legacy` |
|---|---|
| `core`, `loader-bridge`, `tools`, `ci`, `scripts`, `docs`, `work`, `NOTICE`, `harness/`, `settings.gradle`, `testmods/settings.gradle` | `forge/`, `testmods/1.20.1`, `testmods/forge-src`, `testmods/forge-mods.gradle`, `harness/1.20.1/net` |

`PlatformFilesTest.theForgeFileIsWhatItSays` moves to `forge/src/coreTest/java`, which `core/build.gradle` adds to its tests.
It is absent on `main` and runs on `legacy` in the light unit job. No copy of `platform.json`, no skipped test.
Sync from `main` into `legacy` by a merge commit, not a squash, or every later sync conflicts again. That needs a yes.

## Order

| Step | Done when |
|---|---|
| 1. Remap spike | a sample mixin, a shadow of an added member and `Entity.FluidCalcs` come out right in javap |
| 2. Nested rows, prepared `patched.jar` | unit tests (clash, client class, failure); `games` verifies; 26.x output unchanged |
| 3. Userdev patches | `test_inputs.py`; same generated files as from `.refs` |
| 4. `build.sh` to the end | one command from an empty cache; a second run does nothing |
| 5. Tool changes and `forge.gradle` with an empty runtime | the jar builds; `api` finds nothing unresolved |
| 6. Test mod toolchain | `ffmltest` passes on real Forge, server and client |
| 7. First boot | server and client with the jar and no mod, then `every-class` with `allHooks` |
| 8. `hookseams` vocabulary, `DataFiles` | unit tests; `ffmltest` passes without `allHooks` |

## Needs from other areas

- Loader: `forge/runtime.rules`, the list of `pieces`, `fabric.mod.json`, `runtime.json`, `platform.json` redirects, `loader_min`.
- Needs and registries: `forge/by-hand.txt`, `lost.txt`, `hooks.rules` entries until the checks pass; how the 12 extensible
  enums get `create` bodies (`EnumFactories` run by `games` on the patched game is the cheap way); the Forge data-file list.
- Network: the `net` harness and the test mod's channel checks. Client: client checks and their `checks.tsv` rows.
- Everyone: sources in Mojang names; one `ffmltest` check line for each feature, run on real Forge first.

## Spikes

1. Do both remaps work, including mixin strings, overloads and the added nested classes? If tiny-remapper leaves those, a
   class rename by the table runs after it.
2. Can one `testmods` build hold both ModDevGradle plugins, and does `legacyforge` write SRG names and a refmap?
3. Do real Forge's server and client start through `game.py`?
4. Does the userdev jar hold the patches that `.refs` has?
5. How many seams does `hookseams` make for Forge, and how large?

## Risks and unverified

- A Forge member with the name and descriptor of a Mojang-named one could be remapped to the game's. Step 5's check sees it.
- Unverified: userdev layout; the `legacyforge` details; Forge's client config file name; that Fabric API 0.92.13's POM gives
  its modules (only the aggregate jar was found); a server's patched jar against the client's; the licences for shipping the
  table (`NOTICE`).
- The userdev jar is a new download at build time.
- A changed tool jar makes all 26.x versions generate again. Run one and compare before merging.
