# The build-time generators on Forge 1.20.1 (Forge 47.4.32)

Read-only study. Nothing in a worktree was changed. No Gradle, game or network was run.
Paths are relative to `.claude/worktrees/hooks-needs` unless they are absolute. `tools/` below means
`tools/src/main/java/io/github/cmdralph/fabricatedfml/tools/`.

## 1. Short answer

A correction to the question first: the pipeline generates no mixins. Since decision 0008 (which replaces 0003)
it writes each changed game method as a "recipe": Forge's added instructions plus references to runs of the game's
own instructions. So "hard for generated mixins" is answered below as "hard for recipes and for Fabric's mixins".

- The recipe writer works on 1.20.1 data. On an Intermediary remap I made, it wrote 2,154 of the 2,155 methods that
  Forge's patches touch. This ran the writer and copied-code check only, without class verification or linking.
- It does so badly without one fix. It matches variables by their names, and the two 1.20.1 games name them
  differently. Changed recipes carried 40,027 instructions of the patched jar. With names ignored they carried 15,717.
- The other blockers are inputs and names, not the method: how the games are produced, SRG against Intermediary,
  and NeoForge packages and file formats written into the tools.

## 2. Inputs, step by step

`scripts/build.sh` runs `tweaks`, `members`, `hooks`, `hookseams`, `PlatformTables` and `MovedCalls`. Gradle
(`neoforge/neoforge.gradle:85-200`) then runs `compileStubs`, `ownSeams`, `runtimeLibrary`, `defaultClashes`,
`hookCheck`, `lostCalls` and `guardedClasses`.

### 2.1 The game inputs

| Input | 26.x | 1.20.1 |
|---|---|---|
| Plain game | Mojang's client and server jars, real names | The official jar is obfuscated. Forge's installer makes `client-1.20.1-20230612.114412-srg.jar` (Mojang class names, SRG members, 7,436 classes) |
| Game with patches | `minecraft-client-patched-<v>.jar`, ready made | Installer runs `binarypatcher --clean client-srg.jar --apply client.lzma`. The output holds only 1,442 classes (1,434 patched, 8 new), so it must be laid over the SRG jar |
| Fabric's game | Same jar as the plain game | Official jar remapped to Intermediary by Fabric Loader at run time |
| Platform jar | `neoforge-<v>-universal.jar` | `forge-1.20.1-47.4.32-universal.jar` (1,169 classes, SRG member names) |
| Patches | `patches/` inside the userdev jar | `.refs/forge-1.20.1/patches/minecraft` (662 files, 1,938 hunks) |

Facts about these inputs:

- All 5,460 server classes of the plain 1.20.1 jars are byte-identical to the client's.
- `data/server.lzma` in the installer has the same patch record as `client.lzma` for all 1,044 patched classes the
  server has. The rest it marks "new" are mostly client-only (390 of 398). One generation can serve both sides.
  No Forge server install was present, so no patched server jar was compared.
- Patch text uses Mojang class names, SRG member names and `p_` parameter names.
- Hunk line numbers match the line numbers in the patched jar. All 14 `ForgeHooks.onLiving*` calls in
  `LivingEntity` sit on exactly the computed lines. So `patches/PatchLines.java` works unchanged.
- The plain SRG jar keeps Mojang's original line numbers and has `$$N` local names. The patched classes were
  recompiled from decompiled source and have names like `flag` and `f1`.
- No Loom or tiny-remapper output for 1.20.1 exists on disk. I remapped with my own program for the measurements.

### 2.2 What each step needs

| Step | 26.x input | 1.20.1 equivalent and what breaks |
|---|---|---|
| `ci/inputs.py` | NeoForge maven, userdev jar | NeoForge only: raises "is not a NeoForge version" (line 49). Forge needs its own path: installer steps, or our own binpatch reader |
| `tweaks` (`PlatformTweaks`) | `neoforge.mods.toml`, access transformers, `injected-interfaces.json` | `META-INF/mods.toml`; `accesstransformer.cfg` (457 entry lines) in SRG names; no injected-interfaces file (the patches add 81 interfaces to 80 classes). Writes namespace `official` (line 40) |
| `tweaks` (`LaunchChanges`) | NeoForge's class processors and coremod classes | Forge has JavaScript coremods (`method_redirector`, `field_to_method`, `add_bouncer_method`, `field_to_instanceof`, plus `finalize_spawn_targets.json`). `LaunchChanges` finds none of them |
| `members` (`AddedMembers`, `ClassMembers`, `Constructors`, `Shapes`) | Patched and plain game, patch text | Works on bytes, but checks "wholly added by Forge" by member name in the patch text (`PatchText`). With SRG jar names it matched 575 of 665 added methods; with Intermediary names 369 of 668. Names must be mapped back |
| `hooks` (`Selection`, `Alignment`, `ClassPatch`, `RecipeWriter`, `Validation`) | Both games, patches, `hooks.rules`, `by-hand.txt` | Patch file looked up by the class's own name (`patches/Hooks.java:152`, `Platform.java:171`): needs Intermediary to Mojang. `CanonicalCode.lambda` needs the name `lambda$` (line 253), but vanilla lambdas are `m_` or `method_` here. Rules and by-hand lists are 26.x names |
| `hookseams` and `seams/` | Hook list, NeoForge packages and data folders | Constants for `net/neoforged/...` and `data/neoforge/...` throughout |
| `PlatformTables` | mods.toml, `enumextension` JSON | `PlatformTables.java:48,50`. Forge extends 12 patched enums with `RuntimeEnumExtender`, a launch plugin that rewrites `create` methods. No JSON |
| `MovedCalls` | Recipes, both game jars | Reads the recipes and both games; not run |
| `compileStubs`, `runtimeLibrary` | NeoForge, FML, bus, JarJar jars; `runtime.rules` | Forge (SRG names, to be remapped to Intermediary), fmlloader, eventbus, coremods. All of `runtime.rules` is NeoForge names |
| `ownSeams`, `defaultClashes`, `hookCheck`, `lostCalls` | Fabric API and Loader jars on the class path, `lost.txt` | Fabric API 0.92.13 jars in Intermediary with refmaps. `lost.txt` is 26.x. `LostCalls` and `Coverage` hardcode `net/neoforged/` |

### 2.3 Which namespace to generate in

Generate in Intermediary. That is what Fabric Loader hands to us and what Fabric mods' refmaps name.
`core/patch/Original.java` fingerprints the game method from opcodes, slots and member names, and `Recipe` refers
into the game's local variable table. So the build-time plain game has to be instruction for instruction what Loader's
remap produces. Use Loom or tiny-remapper with the same Intermediary file, not a remapper of our own.

The existing name code (`tools/api/ForgeMappings.java`, `ForgeNames.java`) is not enough for this:

- `ForgeMappings.toForge()` covers declarations only; it has no hierarchy, so it cannot remap code.
- Intermediary does not list members whose official name is unobfuscated. 240 SRG names are such and stay SRG
  unless the official name is used as the fallback (for example `getBuffer`, `m_6299_`).
- 188 SRG names map to two different Intermediary names. The key must be owner plus descriptor.
- `ForgeNames` leaves SRG names inside record `ObjectMethods` name strings. My patched jar kept 203 distinct `f_`
  names of that kind.

## 3. What relies on what

**Unobfuscated 26.x.** `PatchText` name matching; patch lookup by class name; the `lambda$` test; the `official`
class tweaker namespace (`PlatformTweaks.java:40`, `AddedMembers.java:75`, `patches/Hooks.java:231`,
`runtime/OurAccess.java:56`, `platform.json`); every name in `hooks.rules`, `runtime.rules`, `by-hand.txt` and
`lost.txt`; class names inside `seams/`, `LaunchChanges` and `DataFiles`; `neoforge.gradle:57` using Loom without
mappings (`settings.gradle:11-12` already declares the remapping plugin).

**Java 21 or 25 class files.** Little. The tools are build-only Java 25 (they use `java.lang.classfile` to verify)
and can read and write 1.20.1's class version 61. `ClassRecipes` writes V17. `EnumPlan.java:92` writes a V21 mixin,
which must become V17. Mixin configs say `JAVA_21` and must say `JAVA_17`.

**Fabric's Mixin fork and MixinExtras.** The generators need neither: they emit recipes, not mixins. Our hand
written runtime mixins do use MixinExtras. Fabric Loader 0.20.1 is the same on 1.20.1 and bundles Mixin 0.17.5 and
MixinExtras 0.5.5, so those are there. Forge 47 itself ships Mixin 0.8.5 and no MixinExtras.

**NeoForge package names.** `Coverage.java:30`, `patches/Selection.java:165`, `patches/Validation.java`
(`PLATFORM`), `runtime/LostCalls`, `runtime/PlatformTables.java:48,50`, `LaunchChanges`, and in `seams/`:
`Facts`, `Feeds`, `HookTriggers`, `DataFiles`, `Game`, `Needs`, `Grouping`, `Reach`, `PlatformsOwn`, `Walk`,
`HookSeams`, `OurMixins`, `Names`, `SeamsCommand`, `ModScan`.

## 4. Measurements

The tools' own `coverage` program, run the same way for both. For 1.20.1 I remapped both games to Intermediary,
renamed lambdas to `lambda$` and the Forge package to `net/neoforged/` so that hooks are counted.

| | 1.20.1 Forge 47.4.32 | 26.3 NeoForge 26.3.0.119 |
|---|---|---|
| Patch files / hunks (my count) | 662 / 1,938 | 884 / 2,353 |
| Classes compared / changed | 7,435 / 903 | 11,179 / 1,922 |
| Classes added / removed | 7 / 1 | 16 / 5 |
| Superclass changed | 5 | 11 |
| Interfaces added / removed | 81 / 4 | 116 / 0 |
| Methods with changed code | 1,918 | 2,042 |
| Recompiled only (unpatched files) | 0 (not shipped) | 792 |
| Methods added / removed | 754 / 29 | 993 / 27 |
| Method access changed | 173 | 745 |
| Fields added / removed / access | 263 / 14 / 214 | 319 / 11 / 217 |
| Methods calling the platform | 609 in 306 classes | 683 in 370 classes |
| Distinct platform methods called | 665 | 840 |

Without the lambda renaming, method-code reads 1,924, but about 75 methods differ each way.

Per method, using the patch-line test:

- 1,426 changed methods are touched by a patch, in 610 classes. Decision 0008 gives about 1,650 in 735 for 26.x.
- 731 added methods are touched, and 489 methods differ without being touched (recompile noise).
- Of the 1,426: 537 are pure insertions, 217 have five or more edit regions, 225 add locals, 637 add jumps.
- Recipe run: 1,423 changed and 731 added written, 338 lambda recipes. One failure (`GameRenderer.pick`,
  "14 instructions in a row are the game's"). Two differ in static-ness.

26.3 rows of `docs/SEAMS.md`: 1,151 seams, 388 reached, 2,626 hook points, 95 done, 145 generated, 2,386 open,
50 mods. I have no 1.20.1 figures for these: the seams programs need the port first.

Fabric API 0.92.13 (53 modules, 275 mixin classes):

- Injectors: 315 `Inject`, 55 `Redirect`, 22 `ModifyVariable`, 15 `ModifyArg`, 5 `WrapOperation`,
  4 `ModifyExpressionValue`. 149 target classes, 112 of them touched by Forge.
- 160 methods in 88 classes are both changed by Forge and targeted by Fabric API. These are the hook clashes.
- For 24 handlers in 20 methods, Forge's method has fewer of the named call or field than the game's. I counted
  `target` strings of member form only (124 handlers).

## 5. Ten patches that look hardest

Figures are from the bytes: instructions, edit regions of an order-aware diff, Fabric API handlers in the method.

1. **`GameRenderer.pick`**. The only method the writer refused: its recipe would have held 14 game instructions.
   It needs a rule or a hand-written entry.
2. **`LiquidBlockRenderer.tesselate`**. 1,204 instructions, 52 regions, 31 of them replacements; one vertex method
   removed from the class. Eight Fabric API handlers, three lose their target.
3. **`LevelRenderer.renderLevel`**. 192 instructions added, 26 new jumps, nine Fabric API handlers. An `Inject` on
   `render` finds its call twice in the game and not at all in Forge's method.
4. **`ServerPlayerGameMode.destroyBlock`**. Small (117 instructions) but +52 -29 in 16 regions. Both Fabric API
   injects lose their calls (`playerWillDestroy`, `destroy`), so block break events clash with Forge's hooks.
5. **Crafting remainders and fuel**: `Recipe.getRemainingItems`, `BrewingStandBlockEntity.doBrew`,
   `AbstractFurnaceBlockEntity.isFuel` and `getBurnDuration`. Forge replaces the game's calls with its own item
   methods. Five Fabric redirects lose their target. Easy to write, impossible to have both without rules.
6. **Capability superclass on `Entity`, `Level`, `ItemStack`, `BlockEntity`**. `CapabilityProvider` has no no-arg
   constructor, so `Shapes.fits` fails and every constructor of the game's must be replaced by Forge's. If one of
   them has to stay the game's for a Fabric mixin, the class keeps its old superclass (`Shapes.replaced`). Fabric
   API has no constructor mixin on these four.
7. **Retyped fields**: `ParticleEngine` providers, `BlockColors`, `ItemColors`, `LootTable` pools. Fabric API shadows
   the old type. `ClassMembers.java:284` leaves a retyped field out (`RETYPED_FIELD`), and keeping both fields
   would leave Fabric reading one that Forge never fills. Ten fields are retyped in all.
8. **`BuiltInRegistries`**. 29 replaced regions across the static initialiser with 53 lambdas; Forge builds its own
   registry wrappers (+159 -30 patch lines). This meets Fabric's registry sync, and `runtime.rules` work of the kind
   done for NeoForge is needed.
9. **`Level.setBlock`**. 28 regions; 65 instructions move into a new method, `markAndNotifyBlock`. Injections by
   mods into the moved part have no point left.
10. **`LevelRenderer.levelEvent`**. The order-aware diff is +1,086 -1,081, but ignoring order it is +8 -2: the
    recompile reordered a 63-case switch. The writer copes, but ordinals differ from the game's for any mixin.

Runners-up: `Player.attack` (32 regions, 4 new locals), `SoundEngine.play` (lost redirect, lambdas),
`Minecraft.<init>`, `LivingEntity.hurt`.

## 6. Reuse and new work

Reuse as they are, or with constants made into platform settings:

- `core/patch` (`Recipe`, `Original`, `ClassRecipes`), `patches/PatchLines`, `Matching`, `RecipeWriter`,
  `ClassPatch`, `CopiedCode`, `Verification`, `NestedClasses`, `BothCalls`, `HookRules` (its format), `HookClashes`,
  `Shapes`, `Coverage`.
- `tools/api/ForgeMappings` and `ForgeNames` as a starting point for the name tables.

Must build:

1. A 1.20.1 input step: SRG jar, apply `client.lzma`, overlay, remap both games and the Forge jars to Intermediary
   exactly as Loader does. Keep a Mojang or SRG view for patch text and patch file names.
2. A hierarchy-aware SRG to Intermediary remapper with the official-name fallback, record name strings and lambdas.
3. Variable matching that does not use names.
4. A lambda test that does not need `lambda$`.
5. A platform description that holds packages, metadata paths, namespace and data folders, replacing the constants.
6. Forge versions of `LaunchChanges` (the coremods), enum extension, access transformer reading, and the
   `ObjectHolderDefinalize`, `CapabilityTokenSubclass` and `RuntimeDistCleaner` launch plugins where they touch
   what we generate or load.
7. New `hooks.rules`, `runtime.rules`, `by-hand.txt` and `lost.txt` for 1.20.1.

## 7. Risks

- If variable matching is not fixed, recipes hold far more of the patched jar, which is against "no code of
  Minecraft's" (decision 0008). The copied-code check did not catch this; it failed one method in both runs.
- A build-time remap that differs from Loader's by one instruction makes `Original` fingerprints fail.
- Superclass replacement depends on no Fabric mod needing those constructors. It affects four central classes.
- Forge ships only the classes of patched files, so there is no recompile noise from unpatched files. But 489
  methods in patched files still differ without a patch; only the line test tells them apart.
- Patch text matching fails quietly: a missed name leaves a member out rather than stopping the build.

## 8. Unverified

- Fabric Loader's run-time remap of 1.20.1 was not produced or compared (instructions, local names, records).
- `loader-bridge` `GameClasses` was not tried on 1.20.1. It uses Loader's private `patchedClasses` map.
- "Names ignored" means I gave every local the same name. That is a measurement, not a design for the matcher.
- `Validation`, linking and class verification were not run on 1.20.1. The recipe run used no `Helpers`
  normalisation and no member generation, and treated added members as present.
- `MovedCalls`, `PlatformTables`, the seams programs and the `runtime/` tools were not run on Forge input.
- Class tweaker behaviour for package access in the `intermediary` namespace was not checked.
- That the server's patched classes equal the client's follows from the patch records, not from a built jar.
- The Fabric API target count ignores targets without owner and descriptor, and `@Shadow` or accessor breakage
  other than the four retyped fields.
- The measurements rest on my own remap. Its scripts are in this folder (`java/src`, `run.sh`, `join.py`).
