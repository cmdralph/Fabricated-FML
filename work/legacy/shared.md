# What core and loader-bridge still assume, for a Forge 47 backend on 1.20.1

Read-only study. Nothing was built or run except small scripts in the scratchpad.

Paths: `W` = .claude/worktrees/hooks-needs. `C` = W/core/src/main/java/io/github/cmdralph/fabricatedfml/core.
`F` = .refs/forge-1.20.1/fmlloader/src/main/java/net/minecraftforge/fml/loading. "Corpus" = the 56 jars in the
downloaded corpus that have mods.toml and no neoforge.mods.toml (not all are 1.20.1 builds).

## Short version

- Core is mostly data-driven through `Platform`, and core and loader-bridge compile with `--release 17`
  (core/build.gradle, loader-bridge/build.gradle), so no newer Java API can be in them. Tests run on JDK 25 only.
- They do not serve Forge unchanged. The biggest gap: nothing remaps SRG names, and the translator leaves the
  original jar in place and only overlays a few classes. 54 of the 56 corpus jars contain SRG names.
- Second: package-based client detection cannot work on intermediary names.
- Third: Forge changes mod classes at load time (four launch plugins). Core has no step for that.
- Load order is close: same hash grouping three times, same sort, same JarJar hashing.

## 1. Metadata (C/metadata/ModsTomlParser.java against F/moddiscovery/ModFileInfo, ModInfo, ModFile)

| Topic | Core today (NeoForge) | Forge 47 |
|---|---|---|
| File | `META-INF/neoforge.mods.toml` (:21) | `META-INF/mods.toml` |
| modLoader, loaderVersion | both optional | both required (ModFileInfo:64-70) |
| Mod id | dots allowed (:30) | `^[a-z][a-z0-9_]{1,63}$` (ModInfo:31) |
| Dependency kind | `type`, four values (:90) | `mandatory` boolean, required (ModInfo:215-216) |
| ordering, side | NONE/BEFORE/AFTER, BOTH/CLIENT/SERVER | same names and defaults |
| Access transformers | `[[accessTransformers]] file=` (:65) | `accessTransformers = ["..."]`; absent means the default file, `[]` means none (ModFile:127-148) |
| Mixin configs | `[[mixins]]` with requiredMods, behaviorVersion | not read; manifest only (see 3) |
| Client-only file | none | `clientSideOnly=true`, file skipped on a dedicated server (ModFileInfo:76, ModDiscoverer) |
| lowcodefml | turned into javafml (:66) | its own loader |
| Placeholders | `${file.*}` | also `${global.mcVersion}`, `${global.forgeVersion}` (StringSubstitutor) |
| displayTest | not read | read by fmlcore ModContainer:63-78, not by the loader |
| features | not read | `[features.<id>]`, checked in ModLoader:151-163 |
| enumExtensions | read per mod | does not exist |

- A string list in `accessTransformers` makes today's parser throw ("is no table").
- Version pattern and default version "1" match Forge. A missing license fails Forge too (ModLoader:101).
- displayTest is handled by Forge's own classes in a runtime library, so core need not carry it.
- features: `javaVersion` and `openGLVersion` are registered by FML (ModLoader:138-139). Core could check Java only.
- Jar types: Forge has MOD, LIBRARY, GAMELIBRARY, LANGPROVIDER. `JarScan.KINDS` (:41) lacks LANGPROVIDER
  (kotlinforforge's nested kfflang jar is one).
- jarjar metadata has the same fields (javap of JarJarMetadata 0.3.19). `NestedJars` fits.
- Module names: securejarhandler 2.1.10 uses `-([.\d]+)` for the version part, as `JarTrees` does. The keyword
  list was not compared.

## 2. Language loaders

- Service: `net.minecraftforge.forgespi.language.IModLanguageProvider`, with `name()` and no `version()`
  (javap of forgespi 7.0.1). `ModLanguages` requires a readable `version()` or a base class. Forge has neither.
- Version = the provider package's Implementation-Version; else, if the code source is a directory, Forge's major
  (LanguageLoadingProvider:95). The published jars give: minecraft "1.0" (mclanguage manifest), javafml and lowcodefml
  none, so "47" through the fallback. That the union path counts as a directory is UNVERIFIED (not run).
- `ModLanguages` takes only the main manifest attribute as jar version; Forge reads the package section too.
- Version lookup method: `net/minecraftforge/fml/loading/JarVersionLookupHandler.getImplementationVersion(Ljava/lang/Class;)`.
- `LanguageInstances.make` takes the version as a function, so the bridge side works as it is.
- FMLModContainer uses `gameLayer.findModule` and `Class.forName(layer, name)`; the existing `redirects` entry fits.

## 3. Mixin

- Configs come from the manifest `MixinConfigs` (MixinPlatformAgentDefault.prepare in mixin-0.8.5.jar). It also reads
  `MixinConnector`, `MixinTokenProviders` and `MixinCompatibilityLevel`. 42 corpus jars use MixinConfigs, one uses
  MixinConnector (starlight). Which bundled and library jars Mixin scans on ModLauncher is UNVERIFIED.
- Core reads manifest configs only for libraries (`MixinConfigs.ofLibrary`); `applied` uses the TOML list.
- Loader picks behaviour from the mod's `fabricloader` bound; below 0.12.0- gives COMPATIBILITY_0_9_2
  (FabricMixinBootstrap.getMixinCompat). `platform.json` can say defaultMixin "0.9.2" with a bound such as 0.11.0.
  `isOldMixin` in LoaderBridge then holds. How far 0.9.2 in the fork equals upstream 0.8.5 is UNVERIFIED.
- `TARGETS_MUST_EXIST` "0.17.4" then never applies to Forge mods. `MIXIN_VERSION` "0.8.7" accepts a `minVersion`
  that real Forge (0.8.5) would refuse. Both are harmless to working mods.
- Refmaps: core reads and keeps only `mappings`. Forge refmaps hold SRG values there and under `data.searge`
  (38 of 81 refmaps in the corpus and its bundled jars). They must be remapped.
- MixinExtras: 15 bundled copies of `mixinextras-forge` in the corpus. Loader has its own, so add
  `io.github.llamalad7:mixinextras-forge` and `mixinextras-common` to `suppliedLibraries`. No other corpus jar
  declares a dependency on the mod id `mixinextras`.

## 4. Names (the main new part)

- Runtime namespace on 1.20.1 production is intermediary (MappingConfiguration). Loader remaps the game before it
  loads mods (MinecraftGameProvider.initialize, Knot:141-142), so `LoaderBridge.gameClasses()` should see
  intermediary classes. Read, not run.
- Class tweakers must say `intermediary` (FabricLoaderImpl.loadClassTweakers). `Platform.namespace` already drives it.
- Must be remapped: every mod and library class (Mojang class names, SRG members), refmaps, mixin annotation strings,
  access transformers, and SRG strings used for reflection. `ObfuscationReflectionHelper` calls need a runtime table.
- ATs: 1248 lines name SRG members, 70 use `<init>` or wildcards, 149 name classes only, 21 other names (Forge-added
  or mod members). The line syntax matches `AccessTransformer`. `convert` (Translator:599) looks names up in the game
  index, so they must be mapped first.
- `Platform.clientPackages` is matched by prefix (Verifier:228). Intermediary classes are `net/minecraft/class_N`,
  so a generated list of client classes is needed. `net/minecraftforge/client/` still works as a prefix.
- `tweakable` prefixes still work.
- Whether one SRG method name can need two intermediary names is UNVERIFIED. The table builder must detect it.

## 5. Changes Forge makes to classes (META-INF/services ILaunchPluginService in fmlloader)

- `RuntimeDistCleaner`: removes `@OnlyIn` members and interfaces of the other side, mod classes included.
- `CapabilityTokenSubclass`: adds `getType()` to subclasses of `CapabilityToken`, from their generic signature.
  Without it mod capabilities do not work.
- `ObjectHolderDefinalize`: strips `final` from `@ObjectHolder` fields.
- `RuntimeEnumExtender`: for any enum, game or mod, that implements `IExtensibleEnum`, replaces the body of static
  `create(String, ...)` with constructor call, `$VALUES` append, cache clear and `init()`; computes frames.
- core's `enums/` package is NeoForge's enumextensions.json and RuntimeEnumExtender (`IExtensibleEnum` under
  `api`, EnumTable:27). Forge needs none of it; it needs the rewrite above. Forge patches that add the interface include
  Rarity, MobCategory, Raid, EnchantmentCategory, RecipeBookType, BlockPathTypes and HumanoidModel.
- `EnumPlan` writes class version V21 (:92), which Java 17 cannot load. It must not run on 1.20.1.
- All core writers use flags 0 (GamePatches, ClassRecipes, ClassShapes, MovedPoints, Redirects). Remapping keeps
  frames. A new rewrite that adds branches must write its own frames.
- Forge's universal jar also has JS coremods (field_to_method, field_to_instanceof, add_bouncer_method,
  method_redirector). They belong to game patching. Whether any touches mod classes is UNVERIFIED.

## 6. Load order, duplicates, dependencies

- Forge groups files by id in a HashMap three times: after the locators, after JarInJar (ModDiscoverer:124, :162) and
  in ModSorter (:46). `LoadOrder.hashed` does the same three times.
- Sort: graph of files, Kahn's algorithm with a priority queue on list position (ModSorter:76-100, TopologicalSort).
  `resolve/Graph.order` is the same. BEFORE and AFTER edges are the same.
- JarInJar selection: the hash codes of identifier, version, entry and result in 0.3.19 are what `JarSelection`
  reproduces, and `isValid` matches. The full iteration order was not traced; test it.
- Difference: Forge's locator list is ModsFolder, MavenDirectory, ExplodedDirectory, Minecraft, Classpath (services
  file), so the game and Forge files come after the mods folder. `LoadOrder.found` puts the platform first (:266).
  It matters only for ids in one hash bucket. Runtime ServiceLoader order is UNVERIFIED.
- Difference: ModValidator lists MOD files, then GAMELIBRARY files twice. Again only bucket order.
- maven-artifact: Forge has 3.8.5, core bundles 3.10.0. On 135 versions and 149 ranges from the corpus, comparison,
  containment and version hashes were identical; 2 range hashes differed (`[1.5.45.+,)` is one).
- Duplicates: newest of each first id wins; a second id in two files stops the launch. Same as core's model.
- Dependencies: only mandatory or optional; a present optional one out of range also fails (ModSorter).
  "0.0NONE" passes, as in core. `VersionSupportMatrix` (:29) makes a `forge` range that holds 47.1.79 pass on 1.20.1.
  Core has no such override.
- The platform's own jar bundles nothing (no jarjar entry in the universal jar).

## 7. Ids, two backends, world guard

- The platform id is only in the FML environment (`Environment.provided`), not registered with Fabric. That holds for
  "forge". Translated metadata depends only on `fabricloader`. Add a test that no mod or `provides` entry is "forge".
- The corpus has Forgified Fabric API; its underscore ids meet Fabric API's dashed ids in `Environment`.
- Both backend jars in one mods folder: both are `fabricated-fml`, each pins its own Minecraft version
  (neoforge/src/main/resources/fabric.mod.json). Loader's solver treats root mods with one id as variants and picks
  one (ModSolver, around :835-860), so only the fitting one should load. UNVERIFIED by a launch.
- Cache and config are shared folders; the cache key holds Minecraft and platform versions.
- World record and `WorldGuard` are platform-neutral. A world moved to another version would warn, as intended.
- A jar for the other platform is not a candidate and is passed over silently (Discovery). A notice could be added.

## 8. neoforge/src, what is NeoForge-only

- src/main holds only the world guard and the per-platform files, not the seams.
  - Same on Forge: `Warning`, `WorldRecorder`, `MissingModsScreen` (needs a remapped build), the guard's idea.
  - Must be rewritten: `WorldOpenFlowsMixin` (`openWorld(String,Runnable)`; 1.20.1 has `doLoadLevel`, per Forge's
    patch), `EditWorldScreenMixin` (`lambda$new$10`), `MainMixin`, `setScreenAndShow`. Targets UNVERIFIED.
  - Own content per backend: platform.json, runtime.json, seams.json, fabric.mod.json; `guardedClasses` must look
    for `net/minecraftforge/`.
- src/runtime and runtime-26.x (our seams): all NeoForge and 26.x. seams.json's 31 seams trigger on `net/neoforged/`
  classes or 26.x methods. The enum mixins and the `net.neoforged.*` replacement classes do not carry over.
  Which seams Forge needs follows from the 1.20.1 patches; not judged here. `Seams` and `FileTriggers` are reusable.
  Forge 47 has tag `remove` too (TagFile patch), so that file trigger applies if the seam is needed.

## 9. Proposal (opinion): where each difference goes

Keep `Platform` as the one switch. Add to platform.json:
- `dialect`: chooses a `ModDescriptors` implementation (path, parse(text, manifest) to `ModFile`, jar types,
  where mixin configs and ATs come from). `ModFile` gains `clientSideOnly`.
- `languageVersions`: from the method (NeoForge) or the manifest (Forge).
- `versionOverrides`, `platformFilesLast`: data for `Rules` and `LoadOrder`.
- A `Names` interface (identity on 26.x): class, member, client-class set. Used by a remap stage that writes a
  full remapped jar into the cache before link and mixin checks. Keys and sha identity stay on the original jar.
- A list of `ClassPass`es (dist cleaner, capability token, object holder, extensible enum) run in that stage.
- `unsupported` for Forge: META-INF/coremods.json and the services ITransformationService, ILaunchPluginService,
  ITransformerDiscoveryService, IModLocator, IDependencyLocator. MixinConnector needs a manifest check.
- Other values: loaders javafml "47", lowcodefml "47", minecraft "1.0"; markers `Lnet/minecraftforge/fml/common/Mod;`
  and `Mod$EventBusSubscriber`; typeChecks for `cpw/mods/modlauncher/TransformingClassLoader` if a corpus language
  needs it.

## 10. Tests

- core has about 1000 `@Test`/`@ParameterizedTest` methods. `TestPlatform` is a made-up platform, so archive, cache,
  link, mixin, patch, report, world-record and most translate tests serve both. All loader-bridge tests do too.
- NeoForge-only: `enums/` tests and `ModsTomlParserTest`.
- Translate fixtures write NeoForge TOML (`type="required"`); run them with a descriptor helper for each dialect.
- Run core and loader-bridge tests on a Java 17 launcher as well. Some fixtures write V21 class files; they are only
  read by the translator, but any test that loads them would fail on 17 (not checked one by one).
- New: a Forge parser test, remap tests (including a failing name), each class pass with a verifier check on Java 17,
  and a recorded order compared with real Forge 47's, as `RecordedOrderTest` does for NeoForge.
