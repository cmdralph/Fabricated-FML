# Legacy (Forge 47.4.32, Minecraft 1.20.1): names

Nothing was run in a game or with Gradle. Jars were read as bytes by scripts in `scratchpad/legacy/py/` (`scan.py`,
`join.py`, `resolve.py`, `verify2.py`, `plain2.py`, `forge.py`).

## Summary
1. A table with only `m_`/`f_` names is not enough. Enum constants, `$VALUES` and some generic methods keep their Mojang
   names in SRG but are renamed by Intermediary. 48 of 55 corpus mods refer to such a field.
2. A flat SRG-name table is not enough either. 189 method names have several Intermediary names.
3. With those two handled, the join is complete: all 49,651 SRG methods and 31,003 SRG fields were found, under the
   computed names, in Fabric Loader's own remapped 1.20.1 client jar.
4. Core has no renaming step. Loader will not rename our mods. They must be in Intermediary before Loader gets them.

## Paths
- `F/` = `.claude/worktrees/agent-a8bad65fdf13fe9be/.cache/platform/forge-47.4.32-client/libraries/`
- `R/` = the main checkout; `FL/` = `R/.refs/fabric-loader/src/main/java/net/fabricmc/loader/impl/`
- `CORE/` = `core/src/main/java/io/github/cmdralph/fabricatedfml/core/` in the hooks-needs worktree

## Corpus basis
`ci/corpus/1.20.1.json` pins 58 jars; all were found. Three of them are Sinytra projects (`connector`,
`connector-extras`, `forgified-fabric-api`). The numbers below leave them out: 55 jars, 36 unique nested jars,
42,092 classes. A first pass included them and printed some of their class names and string constants. None of their code
was read beyond that or copied. "Refs" are constant-pool member references (one per class and member), not instructions.

## 1. What Forge 47 mods have in their bytes
### Classes and members
| What | Count | Mods (of 55) |
|---|--:|--:|
| Game class references, Mojang names (2,388 distinct classes; no `C_`, obfuscated or unknown ones) | 155,117 | 54 |
| `m_` method refs, game owner / mod or library owner / Forge owner | 180,944 / 49,129 / 158 | 53 |
| `f_` field refs, game owner / mod or library owner / Forge owner | 45,274 / 17,529 / 15 | 52 |
| Methods declared with `m_` names, not in mixins (4,897 are bridges) | 40,865 | 49 |
| The same in mixin classes | 416 | 27 |
| Fields declared with `f_` names, not in mixins (hiding a game field) | 7 | 4 |
| `invokedynamic` lambdas whose interface method name is `m_` (of 44,205 lambda sites) | 3,909 | 44 |
| Record components in mods' records with SRG names (of 3,412) | 0 | 0 |
| `p_123_` names in local variable tables / `MethodParameters` (cosmetic) | 15,318 / 7 | 32 / 1 |

53 of 55 mods use SRG member names. There are 12,178 distinct names referenced and 1,988 declared.

Plain (not `m_`/`f_`) refs to game members all resolve to a vanilla, Forge or JDK member, except 42 refs (20 distinct) in
`kotlin-for-forge`, such as `PoseStack.pushPose()`. Those are Mojang names that were never reobfuscated. They should fail
on real Forge too (inferred, not run).

### Strings and reflection
- `ObfuscationReflectionHelper`: 50 calls (`findField` 17, `getPrivateValue` 14, `findMethod` 9, `setPrivateValue` 5,
  `remapName` 5). 34 pass a literal SRG name; 16 pass another string or a computed one.
- SRG names in code string constants: 33 in classes that use the helper (8 mods), 8 elsewhere (`taczaddon`).
- The helper calls `FMLLoader.getNameFunction("srg")`
  (`.refs/forge-1.20.1/fmlcore/.../ObfuscationReflectionHelper.java`, `remapName`). Our FML stand-in can supply that
  function. It gets no class, so for the 189 names it must try each candidate.
- Mod-made annotations can hold SRG names too (`zeta`'s `DelegateInterfaceMixin`, 2 uses).

### Access transformers (`META-INF/accesstransformer.cfg`; listed ones per `ModFile.java:125-140`)
41 files in 39 mods, 915 lines: 108 classes; 591 fields (585 SRG, 6 plain); 199 methods (171 SRG, 28 plain, mostly
`<init>`); 17 wildcards. Class names are dotted Mojang names. A few lines are stale (`field_146331_K` in
`the-lost-cities`).

### Mixins
| What | Count | Mods |
|---|--:|--:|
| Mixin configs (42 jars name configs in the manifest `MixinConfigs`; 30 configs have a plugin) | 73 | 41 |
| Mixin classes (1,051 target the game) | 1,266 | 40 |
| Mixin classes without a refmap entry (160 of them target the game) | 338 | 31 |
| Refmap files / entries / entries with SRG names | 45 / 1,884 / 1,758 | 40 |
| `@Shadow` fields: SRG / other | 518 / 119 | 29 / - |
| `@Shadow` methods: SRG / other | 192 / 27 | 22 / - |
| `@Overwrite`: SRG / other | 130 / 8 | 5 / 4 |
| `@Accessor` / `@Invoker` (9 accessors name SRG directly) | 248 / 73 | 22 / 18 |
| Injector `method`: via refmap / SRG written directly / plain, no refmap | 1,297 / 17 / 124 | 37 / 6 / 16 |
| `@At target`: via refmap / SRG written directly / plain, no refmap | 405 / 5 / 127 | 29 / 2 / 17 |
| Selectors naming `lambda$...` | 9 | 7 |

- 38 refmaps have `data.searge`, identical to `mappings`. 6 have only a `data["named:intermediary"]` key, but their values
  are SRG (626 of 704 entries). So the key name says nothing about the namespace. 1 has no `data`.
- Plain selectors without a refmap still hold Mojang class names in descriptors, which must be renamed.
- Some selectors target SRG-named overrides in other mods (`chloride` targets JEI's `m_87963_`). Those rename too.
- Refmap keys are the strings written in the annotations. If an annotation string is rewritten, its key must follow.

### Coremods and launcher services
No JavaScript coremod in the 55. The only `META-INF/coremods.json` files in the pins are in the three Sinytra jars.
Forge itself ships four (`.refs/forge-1.20.1/src/main/resources/META-INF/coremods.json`) that call
`ASMAPI.mapMethod`/`mapField`; those belong to the runtime library and hooks. `kotlin-for-forge` brings a language
provider. `better-mods-button` is a signed jar, so renaming must drop signatures.

## 2. Where an SRG to Intermediary table comes from
### Files
| File | Format | Gives | Where it is now |
|---|---|---|---|
| `F/de/oceanlabs/mcp/mcp_config/1.20.1-20230612.114412/*.zip`, `config/joined.tsrg` | `tsrg2 obf srg id`; also extracted as `*-mappings.txt` | obf to SRG members (classes are `C_123_`) | Forge installer |
| `F/.../*-mappings-merged.txt` | `tsrg2 left right` | obf to Mojang class names, SRG members | installer output |
| `F/net/minecraft/client/1.20.1-20230612.114412/*-mappings.txt` | ProGuard | Mojang class names (SHA-1 `6c48521e...`, matches the version manifest) | Forge installer |
| `R/.cache/libraries/net/fabricmc/intermediary/1.20.1/intermediary-1.20.1.jar`, `mappings/mappings.tiny` | tiny `v1 official intermediary` | obf to Intermediary | not in the Forge or corpus caches; in `R/.cache` and the agent-a8bad worktree's `.cache`; Loader carries it at run time |
| `R/.cache/versions/1.20.1/client.jar` (SHA-1 matches the manifest) | jar, obfuscated | the hierarchy | harness cache |

The key is the obfuscated name: `(class, name, descriptor)`. All 7,436 classes of `joined.tsrg` are in the client
mappings and the client jar, so the server jar and server mappings are not needed. Forge runs Mojang class names with SRG
members (`srg` client jar plus Forge's patched classes, `fmlloader/.../CommonClientLaunchHandler.java:31-32`).

### Join rules
- Intermediary lists a method only where it is first declared. Walk the superclasses and interfaces.
- Skip private and static methods of supertypes. Without this, `ChestBoat.m_213775_` and `TextureAtlas.m_7673_` come out
  wrong.
- 308 SRG methods have no Intermediary entry anywhere. They keep the obfuscated name, which is a readable one
  (`m_252961_` to `rotation`).
- 23 classes are not obfuscated and keep their Mojang name. 7,413 are renamed.
- Check: every computed `(class, name, descriptor)` exists in `R/run/1.20.1/{client,server}/.fabric/remappedJars/`.
  Client: 49,651 of 49,651 methods, 31,003 of 31,003 fields. Server: 38,242 and 22,618 (the rest are client classes).

### Plain names that Intermediary renames
| Kind | Table entries | Can it be read from the Intermediary game jar at launch? |
|---|--:|---|
| Enum constants (`NONE`, `UP`) | 1,570 | yes, all: `<clinit>` has the name string and the `putstatic` |
| `$VALUES` | 350 | yes, by structure |
| Specialised generic methods (`compareTo`, `encode`, `test`) | 289 | 278 through a bridge of the same name; 11 not (`add`/`set`/`remove` on three array tags, two `main`) |

The corpus has 17,868 field refs (48 mods) and 310 method refs (34 mods) that need these.

### What may be shipped, and size
- Kickoff point 14 allows Mojang class names only. Class rows need them. Member rows are SRG to Intermediary.
- Two groups carry words equal to Mojang member names: the 2,209 rows above, and the 308 unobfuscated targets. They come
  from MCPConfig and the obfuscated jar, not from Mojang's mapping file. Deriving the 2,209 at launch avoids shipping
  nearly all of them.

| Part | Rows | Raw | Deflated |
|---|--:|--:|--:|
| Classes (Mojang to Intermediary) | 7,413 | 620 KB | 76 KB |
| Members with one target name | 64,036 | 1.40 MB | 334 KB |
| Exceptions: owner, SRG name, descriptor, target | 3,273 | 556 KB | 32 KB |
| Plain names, if shipped | 2,209 | 173 KB | 27 KB |

About 2.6 to 2.8 MB raw and 440 to 470 KB compressed, as plain text. MCPConfig's licence is UNVERIFIED (the zip holds no
licence file); Intermediary's too.

## 3. Members that differ
### One SRG name, several targets
- 3,059 of 33,222 `m_` names are declared in more than one class (up to 179). 189 have several Intermediary names.
- `f_` names (31,003 fields and 1,076 record accessors) each have one target. A record's field and accessor share it
  (`comp_`).
- Causes: a specialised generic method gets its own Intermediary name (`AshParticle$Provider`: `method_24463`, its bridge
  `method_3090`, both `m_6966_`), and covariant returns (`BlockPos.m_121945_`: `method_10093` and `method_35851`).
- So lookup is by owner hierarchy, name and descriptor. 45 of 55 mods touch these names (5,475 declarations, 7,885 refs).

### Renaming against the corpus (simulated on names, not by writing jars)
- Method refs: 140,923 are on the declaring class and 89,089 are inherited.
- Mixin members do not resolve through the mixin's own supertypes: 319 declarations and most of 608 field refs. They need
  the `@Mixin` targets' hierarchy. 6 unresolved field refs have a non-mixin owner.
- A mod interface can declare a game method that a subclass inherits (`IMerchantWizard.m_9236_`, `IMaid.m_6147_`). For an
  ambiguous name this needs the implementing classes.
- No class ended up with two methods of the same name and descriptor after renaming.

### Names Forge adds (patched client jar against SRG client jar)
- 1,442 patched classes, 8 new (6 anonymous). 651 added non-synthetic methods (485 names), 86 added constructors,
  331 fields (78 synthetic-looking), 15 added overrides with SRG names, 7 changed superclasses, 81 classes with added
  interfaces.
- Corpus use: 249 distinct added members (1,516 refs, 42 mods) and 257 through Forge's interfaces or supertypes
  (1,233 refs, 40 mods). These keep their names; the runtime library has to add them.
- Forge's universal jar is SRG-named (3,395 SRG refs, 422 `m_` declarations), so it needs the same renaming.
- 493 of 2,496 vanilla lambdas in patched classes are called `lambda$name$N` in Forge, not `m_`. Mixins of `create` (2)
  and `radium` (1) name such lambdas on game classes. They need a Forge-lambda to vanilla-method map.

### Bridges and sides
- `joined.tsrg` names all 903 bridges; Intermediary names none. Loader's remapper renames them (895 found on the client).
- 1,976 of 7,436 classes are client only. Shared classes have the same members in both jars. Both mapping files cover both
  sides. On a server, a lookup that reads the running game lacks the client classes' supertypes; ship supertypes in the
  table if a client and a server must produce the same output.

## 4. What core has, and what renaming needs
### Today
- No class is renamed. `CORE/translate/Translator.java:633-659` writes an overlay jar (class tweaker and a few changed
  classes) beside the untouched mod jar. `loader-bridge` puts both on the class path (`bridge/ClassPath.java:22-28`).
- `CORE/access/AccessTransformer.java` parses lines and matches members by name and descriptor against the game's index
  (`convert`, `one`). It does no renaming. `ClassTweaks.write` takes a namespace, set from `Platform.namespace`.
- `CORE/mixin/Refmap.java` reads `mappings` and resolves a reference. `Selector.java` parses owner, name, descriptor,
  quantifiers and regex, but cannot write one back. `MixinConfig.java` gives package and refmap.
- `CORE/bytecode/Redirects.java` is an ASM visitor for calls and `instanceof`. `ClassIndex.ClassInfo` has superclass,
  interfaces and members (`bytecode/ClassIndex.java:54`). `asm-commons` is already a `compileOnly` dependency.

### Needed
1. A table loader, and a lookup over the hierarchy of game, Forge, mod and library classes, keyed by SRG-side names.
   The only game jar at run time is Intermediary, so the game's hierarchy has to be mapped back or shipped.
2. An ASM `ClassRemapper`: class, field and method names, descriptors, signatures, record components, `EnclosingMethod`,
   inner classes, annotation types and class values.
3. `invokedynamic`: ASM's `Remapper.mapInvokeDynamicMethodName` returns the name unchanged (checked in asm-commons 9.10.1),
   so lambda names must be mapped from the interface in the descriptor.
4. Strings: exact SRG names, game class names in dot or slash form, descriptors, and `ObfuscationReflectionHelper`.
5. Mixins: rename members by the targets' hierarchy (keep `shadow$` prefixes), rewrite selectors in all their forms,
   refmap values and all `data` sections, `@Accessor`/`@Invoker` values and derived names, `targets` strings.
6. Access transformers: map class and member names before `convert`. The same for Forge's own file.
7. Jar handling: a new full jar in the cache (the input is never written), nested jars renamed too, signatures removed.
   The table's hash joins the cache key (point 9).
8. Order: rename first, then link and mixin checks, so they compare with the Intermediary game.

## 5. What Fabric Loader 0.20.1 offers
- It remaps the game from obfuscated to Intermediary at launch (`MinecraftGameProvider.java:321-370`), before mods load.
  The result is the `.fabric/remappedJars` jar used above.
- It remaps mods only in development: `FL/FabricLoaderImpl.java:215` sets `remapRegularMods = isDevelopmentEnvironment()`,
  and `RuntimeModRemapper.remap` (`:250-260`) also needs `fabric.remapClasspathFile`. It takes discovered candidates, so
  mods we add afterwards never reach it.
- Its Mixin remapper is added only in development (`FL/FabricLoaderImpl.java:265-290`). In production, Mixin uses
  refmap `mappings` as written unless an obfuscation context is set (`ReferenceMapper.remapWithContext`); Loader's Mixin
  bootstrap sets none that I saw.
- Its mappings have only `official` and `intermediary`. `MappingResolver` knows nothing of SRG.
- It bundles tiny-remapper 0.15.0 and mapping-io 0.9.1, relocated under `net.fabricmc.loader.impl.lib`
  (`.refs/fabric-loader/build.gradle:115-117,207-208`). They are internals, and tiny-remapper needs a class path in the
  source names, which does not exist for SRG.
- So translated mods must be fully in Intermediary (classes, members, refmaps, tweakers) before Loader sees them.

## Opinions
- Write our own remapper on ASM in `core`, driven by a table with flat rows plus exception rows. Generate and check the
  table at build time against a remapped jar, as done here.
- Ship class rows and SRG member rows. Derive enum constants, `$VALUES` and bridged methods at launch; decide with the
  owner about the last 11 and the 308.
- Decide whether the three Sinytra jars stay in the legacy corpus. They are launcher-level tools (launch services,
  coremods) and would likely count against the 80% bar.

## Unverified
- No renamed jar was written, linked or loaded. Coverage is from name lookup only.
- Forge's server-side patched classes (no server install cached).
- What FML's production launch puts on the class path beyond the source lines cited.
- Mixin 0.8.5 to 0.8.7 behaviour differences, MixinExtras, and what the mixin plugins do with names.
- How to derive the Forge-lambda map; only the counts were taken.
- MCPConfig and Intermediary licences.
