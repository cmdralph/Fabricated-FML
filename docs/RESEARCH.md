# Research: modern target (26.x)
Date: 2026-12-21. Read from source; nothing was run. Where a fact says `jar`, a jar was inspected with `javap` or `unzip`.
UNVERIFIED means not established: check before relying on it.
## Pins and sources
| MC | Java | Fabric API (`ci/versions.json`) | Fabric API tag in `.refs` | NeoForge | FML | Mixin |
|---|---|---|---|---|---|---|
| 26.1.2 | 25 | 0.155.5+26.1.2 | 0.155.3 (`1abe282`) | 26.1.2.130 | 11.0.15 | 0.17.4 |
| 26.2 | 25 | 0.161.2+26.2 | 0.161.0 (`6a8ed6b`) | 26.2.0.95 | 11.0.16 | 0.17.4 |
| 26.3 | 25 | 0.170.0+26.3 | 0.169.4 (`798eca0`) | 26.3.0.119 | 12.0.17 | 0.17.5 |
| 26.4.1 | 25 | 0.170.0+26.4.1 | 0.169.4 (`16c0f48`) | 26.4.1.4-beta | 13.0.0 | 0.17.5 |
| 1.20.1 | 17 | 0.92.13+1.20.1 | none | Forge 47.4.32 | none | 0.8.5 |

- 26.4's latest hotfix is 26.4.1 (`neoforge-26.4/gradle.properties` `minecraft_version`). Loader 0.20.1 is `cb9523b`.
- NeoForge: 26.1.x `86fc2f8`, 26.2.x `b6c967a`, 26.3.x `4dfee60`, 26.4.x `b3a7868`. Forge 1.20.1 `ff5a886`.
- FML: sources jars (`fml-src/<v>`). FML and Mixin columns: `NF<v>/gradle.properties:37,43`.
- The `.refs` Fabric API tags are older than the pins. Re-check Fabric API facts at the pinned versions.
## Path notation
Paths are relative to `.refs/` unless they start with `~`. `<v>` is 26.1 to 26.4 (`26.1.2` for Fabric API).
- `FL/` = `fabric-loader/src/main/java/net/fabricmc/loader/impl/`; `FML/` = `fml-src/13.0.0/net/neoforged/fml/`
- `FLM/` = `fabric-loader/minecraft/src/main/java/net/fabricmc/loader/impl/game/minecraft/`
- `NF<v>/` = `neoforge-<v>/`; `N/` = `neoforge-26.3/src/main/java/net/neoforged/neoforge/`; `P/` = `NF<v>/patches/net/minecraft/`
- `SYNC/` = `fabric-api-<v>/fabric-registry-sync-v0/src/main/java/net/fabricmc/fabric/mixin/registry/sync/`
- `jar` = `~/.gradle/caches/neoformruntime/artifacts/minecraft_<v>_client.jar` (the 26.4 jar is 26.4, not 26.4.1)
## 1. Kickoff facts re-checked
| Kickoff fact | Status | Note and evidence |
|---|---|---|
| `Knot.init` order, earliest code, no custom `GameProvider` | Confirmed | s. 2; `Knot.java:164-184` |
| Replace `mods`, update `modMap`, add to class path | Refined | More duties, section 2 |
| Resolution is finished; resolve translated mods ourselves | Confirmed | Also: injected mods' `depends` are never checked |
| Game classes not loadable; bytes via `minecraft` container | Refined | Client resources can resolve early (s. 2) |
| Class tweakers: Minecraft packages only; all targets inside | Refined | `com/mojang/math` needs a newer list (s. 2) |
| Loader 0.18.0 first bundles class tweakers; Mixin level from `fabricloader` dependency | Confirmed | s. 2, 3 |
| Registry freeze delayed until after `main`/`client` | Refined | `initCache` still runs per entry (section 8) |
| Patch counts (all rows); 160 classes in 26.4; Mixin fork; NeoForge load order | Confirmed | counted; s. 3, 5 |
| 0.14 to 0.16 order, non-Fabric jar warning, `d70742f`, coremods, prior art | Not re-checked | `.refs` API is `798eca0` |
## 2. Fabric Loader: entry and adding mods
### Order
`load()` :142, `freeze()` :143, `loadClassTweakers()` :145, `FabricMixinBootstrap.init` :147, `initializeTransformers` :150,
`unlockClassPath` :152, `preLaunch` :156 (`FL/launch/knot/Knot.java`; same lines in 0.18.0, 0.18.4, 0.19.5). `freeze()` adds
non-builtin mods to the class path, then adapters, then entrypoints (`FL/FabricLoaderImpl.java:112-119,371-384`). The adapter
constructor runs inside it; a thrown exception becomes a `RuntimeException` (`:501-505`).
### Swapping `mods`
- `protected List<ModContainerImpl> mods` (`FL/FabricLoaderImpl.java:89`). Set a new list by reflection; never add to the old one.
- The running adapter loop keeps the old list (`:494`). Entrypoints (`:511`), tweakers, mixin configs and later `getAllMods()`
  calls (`:464`) see the new one. `modMap` (`:87`, final) is changed in place: the id and every `getProvides()` entry.

For each added mod, we must:
1. Reject duplicate ids (`addMod` would overwrite, `:287-297`).
2. Apply `loadsInEnvironment(EnvType)`. Dependencies, `provides` conflicts and nested jars are not checked for us.
3. Call `addToClassPath` for each `getCodeSourcePaths()` entry (`FL/launch/knot/Knot.java:259-263`).
4. Instantiate its language adapters with the target class loader into private `adapterMap`, rejecting duplicates.
### Reflective recipe (same in 0.18.0, 0.18.4, 0.19.5, 0.20.1)
- Public `ModMetadataParser.parseMetadata` (`FL/metadata/ModMetadataParser.java:41-42`), package-private
  `ModCandidateImpl.createPlain(paths, metadata, false, nested)` (`FL/discovery/ModCandidateImpl.java:73-75`), then public
  `new ModContainerImpl(candidate)` (`FL/ModContainerImpl.java:51`).
- Build our own `VersionOverrides` and `DependencyOverrides`: `getDependencyOverrides()` exists only in 0.20.1.
- The metadata stream can be in memory, so `fabric.mod.json` can be generated. The tweaker file must be in the mod's roots.
- Generate `"depends": {"fabricloader": ">=..."}` (section 3) and unique mixin config names. That bound is not enforced for
  injected mods: put the real minimum Loader in our outer jar's `depends`.
### Reading game bytes during `freeze()`
- `getClassByteArray` throws before unlock (`FL/launch/knot/Knot.java:305`).
- `KnotClassLoader.getResource*` falls back to the app loader (`FL/launch/knot/KnotClassLoader.java:65-102`). So game resources
  resolve on a client whose jar is on the launcher class path, and not on a bundler-started server. Do not use a null resource as
  a "not visible" test.
- Read through `getModContainer("minecraft").getRootPaths()` and search every root (`FLM/MinecraftGameProvider.java:118-133`).
- A bundler server is unpacked and the unbundled jar is the game jar (`FLM/MinecraftGameProvider.java:214-218`).
- Jar, 26.3 only: the client jar holds client and common; the extracted server jar holds server and common
  (`~/.gradle/caches/fabric-loom/26.3/`). The bytes read are before tweakers and entrypoint patches.
### Class tweakers
- Library: access-widener 2.1.0 (0.17.3), class-tweaker 0.2 (0.18.x), 0.3.0 (0.19.5, 0.20.1) (`build.gradle:116` per tag).
- 0.3.0 jar: adds injected interfaces and their signature at runtime. `[transitive-]inject-interface` needs `classTweaker v1`,
  `[transitive-]extend-enum` needs `v2`. A namespace mismatch is an error.
- 26.x header: `classTweaker v1 official`; `fabric.mod.json` key `accessWidener` (`FL/metadata/V1ModMetadataParser.java:143-148`).
- All files merge (`FL/FabricLoaderImpl.java:93,529-546`). Generics use the target's type variable names.
- Applied to `net.minecraft.*`, `com.mojang.{minecraft,rubydung,blaze3d}.*`, the default package, and in 0.19.5+ also
  `renderpearl`, `math`, `realmsclient` (`FLM/MinecraftGameProvider.java:159-170`). Never to mod or `net.neoforged` classes.
- All four NeoForge lines inject into `com/mojang/math/Transformation`, so 0.18.x cannot cover them.
- Package-access widening needs the `named` namespace or `fabric.fixPackageAccess` (`FL/transformer/FabricTransformer.java:36`,
  `FL/launch/MappingConfiguration.java:164`). Never on 26.x: each package-private or protected member needs an explicit entry.
### Minimum Loader version
- 0.18.0 interface injection; 0.18.4 Fabric API 26.1.2/26.2; 0.19.0 NeoForge's Mixin level; 0.19.3 Fabric API 26.3; 0.20.0
  Fabric API 26.4 (registry-sync's `fabric.mod.json`, `.refs` tags). `com.mojang.math`: 0.19.5 or earlier.
## 3. Mixin levels and configs
### Level per mod (`FL/launch/FabricMixinBootstrap.java:105-156`, `FL/launch/FabricMixinVersions.java:37-43`)
| Loader bound at least | 0.20.1 table | 0.19.5 | 0.18.4 | 0.18.0 |
|---|---|---|---|---|
| 0.20.0 | 17005 (0.17.5) | 17004 | 17000 | 16005 |
| 0.19.4 | 17004 (0.17.4) | 17004 | 17000 | 16005 |
| 0.19.0 | 17001 (0.17.1) | 17001 | 17000 | 16005 |
| 0.18.4 | 17000 | 17000 | 17000 | 16005 |
| 0.17.3 / 0.16.0 / 0.12.0- | 16005 / 14000 / 10000 | same | same | same |
| no bound or no match | 9002 (0.9.2) | same | same | same |

- The bound is the minimum of all `depends` (and negated `breaks`) on `fabricloader`. `"*"` gives 9002.
- A too-high bound on an injected mod does not fail; that Loader's highest entry is used.
- Bundled Mixin / MixinExtras: 0.17.3 and 0.18.0: 0.16.5/0.5.0; 0.18.4: 0.17.0/0.5.0; 0.19.5: 0.17.4/0.5.5; 0.20.1: 0.17.5/0.5.5
  (`gradle.properties` per tag).
### NeoForge's rules
- `DEFAULT_BEHAVIOUR_VERSION` = 17001 in all four FML (`FML/loading/mixin/MixinFacade.java:95`, `:89` in 11.0.x).
- `behaviorVersion` below 0.17.1 or above the running Mixin is a loading error and the config is skipped (`MixinFacade`).
- `[[mixins]]` keys: `config`, `requiredMods` (all must be present, else skipped), `behaviorVersion`
  (`FML/loading/moddiscovery/ModFileParser.java:61-83`, `MixinFacade.java:203-204`). A parse error drops all of that file's
  configs.
- Manifest `MixinConfigs`/`MixinConnector` of ordinary mod jars are not processed. They count only for plugins and game libraries
  (`fml-src/11.0.15/net/neoforged/fml/loading/mixin/MixinFacade.java:173-179`).
- MixinExtras 0.5.5 ships as jarJar `mixinextras-neoforge` (`NF<v>/gradle.properties:45`); a second copy clashes (inferred).
### Registering NeoForge configs ourselves
Fabric sets the level per mod, NeoForge per config, and `decorate` cannot overwrite a key. So per-config `behaviorVersion` needs
our own `Mixins.addConfiguration`, then `decorate` with `fabric-modId` and `fabric-compat` at once (undecorated means 17005).
Neither late hook is safe in general (jar, sponge-mixin 0.17.5 `FabricUtil`, `MixinProcessor`; not run):

| Hook | Problem |
|---|---|
| Our config plugin's `onLoad` | Adding during Mixin's iteration throws `ConcurrentModificationException` unless ours is last |
| `preLaunch` | Late configs are selected only while no class has had a mixin applied; after that they are silently ignored |

- The deterministic route: synthetic Fabric mods list the configs before `FabricMixinBootstrap.init`, one mod per (mod, level),
  with `requiredMods` filtered when generated. Adapter constructors run early enough. Duplicate config names throw.
- `FMLLoader`/`LoadingModList` state must exist before any mod config plugin is processed.
### Transform order and Mixin service
- Entrypoint patch, then tweaker/access/env strip, then Mixin (`FL/launch/knot/KnotClassDelegate.java:465,436`). Mixins can target
  `net.neoforged.*` and mod classes that Knot loads and has not yet loaded.
- NeoForge never references FML's mixin service classes. Do not run `MixinFacade` (it installs FML's service).
- If FML classes are embedded, drop `META-INF/services/org.spongepowered.asm.service.IGlobalPropertyService`.
## 4. FML classes the runtime needs
### What NeoForge 26.4 uses
`FMLLoader` (`getCurrent`, `getCurrentOrNull`, `getGameDir`, `getLoadingModList`, `getVersionInfo`, `isProduction`),
`FMLEnvironment`, `FMLPaths`, `ModList`, 8 `ModLoader` statics, `ModLoadingContext`, `ModWorkManager`, `FMLConfig`,
`ConfigTracker`, `ImmediateWindowHandler`, `StartupNotificationManager` (`neoforge-26.4/src/main/java`, e.g.
`net/neoforged/neoforge/server/command/DumpCommand.java:71,91`).
### Keep, replace, drop
- Reuse: neoforgespi, jarcontents, jarmoduleinfo, moddiscovery, modscan, `ModSorter`, `LoadingModList`, `LanguageProviderLoader`,
  `ModList`, `ModLoader`, `ModContainer`, `FMLPaths`, `FMLConfig`, config, events, i18n, `AutomaticEventSubscriber`, logging.
- Also keep `loading.BackgroundWaiter` (patched client Main calls it, `P/client/main/Main.java.patch:25-27`),
  `EarlyLoadingScreenController`, `StringSubstitutor`, `StringUtils`, `LogMarkers`, `ProgramArgs`, `SidedThreadGroups`.
- Keep or stub `startup.FatalErrorReporting`, `FatalStartupException`, `StartupArgs`: `ClientModLoader` imports the first
  (`neoforge-<v>/src/client/java/net/neoforged/neoforge/client/loading/ClientModLoader.java:27`, `:28` in 26.2).
- Drop: the rest of `startup/`, classloading loaders, `EarlyServiceDiscovery`, `mixin/`, `log4j2.component.properties`.
- Replace `FMLLoader` (same package): the members above, `getLanguageLoadingProvider` (`FML/loading/FMLLoader.java:763-776`),
  `getGameLayer`, `getBindings`, `getCurrentClassLoader`, `getProgramArgs`, `getModFileByClass`, `addCloseCallback`, `close`.
- One FML build cannot serve all lines: 11.x has `ModConfig.Type` COMMON/SERVER (12+ LOCAL/SYNCED) and `fml.VersionChecker`.
  12.0.17 and 13.0.0 differ only in the version constant and the `detectProduction` probe (`FML/loading/FMLLoader.java:596`).
### JPMS breaks on Knot
| Where | Problem | Fix |
|---|---|---|
| `FML/javafmlmod/FMLModContainer.java:57` | `gameLayer.findModule` finds nothing | replace it; use Knot's unnamed module |
| `FML/loading/BuiltInLanguageLoader.java` | no package version, so it throws | return `FMLVersion.getVersion()` |
| `FMLLoader` game layer, bindings | `ServiceLoader` over a layer | `ModuleLayer.empty()`; `ServiceLoader` with Knot loader |
### Construction recipe
1. `new ModDiscoverer(launchContext, List.of(ourLocator)).discoverMods(List.of())`
   (`FML/loading/moddiscovery/ModDiscoverer.java:52,65`). No game, mods-folder or dev locators. Our locator adds `minecraft` and
   `neoforge`.
2. Set `versionInfo` and `versionSupportMatrix`, then `ModSorter.sort`; assign `loadingModList`.
3. Create `LanguageProviderLoader` (package-private constructor), make `getLanguageLoadingProvider()` return it, then call
   `identifyLanguage()` on every game-content `ModFile`. Only `FMLLoader.create` calls it (`FML/loading/FMLLoader.java:382-385`);
   without it `ModInfo.getLoader()` is null (`FML/loading/moddiscovery/ModFile.java:128,183`).
4. Assign `backgroundScanHandler = new BackgroundScanHandler(loadingModList.getAllModFiles())` (`FMLLoader.java:726`).
5. `ModLoader.gatherAndInitializeMods`: waits for scan, builds `ModList`, `loadMod` per mod, constructs in dependency order.

- `FMLModContainer` needs one public constructor; injectable once each: `IEventBus`, `ModContainer`, `FMLModContainer`, `Dist`.
- `@EventBusSubscriber` static methods go to the mod bus for `IModBusEvent`, else `getBindings().getGameBus()`.
- Still ours to apply: access transformers, mixin configs, enum extensions (`RuntimeEnumExtender`), `SimpleProcessorsGroup`.
- Bundle: bus 8.0.5, typetools, night-config, maven-artifact, plexus-utils, JarJar selector and metadata, mergetool `api`.
- Jar, 26.3 version JSON: vanilla already ships guava, gson, log4j, slf4j, commons-lang3, jopt-simple, mojang logging.
## 5. NeoForge lifecycle vs Fabric entrypoints
### NeoForge order (26.3)
| Point | What runs | Evidence |
|---|---|---|
| `Bootstrap` | `GameData.vanillaSnapshot()` | `P/server/Bootstrap.java.patch` (26.3) |
| Client `Main`, after validate | `ClientModLoader.begin()` | `P/client/main/Main.java.patch` |
| `Minecraft.<init>` | resource packs, `ClientBootstrap`, `initClientHooks`, `finish()` | `P/client/Minecraft.java.patch` |
| Server `Main` | `ServerModLoader.load(false)` before `DedicatedServerSettings` | `P/server/Main.java.patch:24` |
| `begin` | construct, new registries, unfreeze, `RegisterEvent`s, freeze, configs, bus | `internal/CommonModLoader.java:46-70` |
| `load` | common setup, sided setup, registration events, IMC, load complete, network lock | same, `:72-88` |
| Server start | `AboutToStart` (before `loadLevel`), `Starting`, `Started` | `N/server/ServerLifecycleHooks.java:96-112` |

- `ServerModLoader.load` runs begin then load. The client runs load inside `finish()`. Sync tasks use thread
  `modloading-sync-worker` (`FML/ModWorkManager.java:23`).
- `RegisterEvent` order: attribute, data component type, particle type, vanilla order, the rest sorted
  (`N/registries/GameData.java:129-133`).
- 26.1/26.2: configs are `COMMON`, not `LOCAL`.
- 26.4: `ClientBootstrap` stays in `Main`; no `GameData`, registry steps are `RegistryManager` instance methods.
### Client hooks and API changes
- 26.1 to 26.3 `initClientHooks` has `MenuScreens.init()` and `RegisterRenderers` (`neoforge-26.3` `ClientHooks.java:815,824`).
- 26.4 has no menu-screen, renderer or particle-provider event. It adds `NewClientRegistryEvent` and `RegisterEvent` for
  `BuiltInClientRegistries` inside `ClientModLoader.begin()`, before `Minecraft` exists.
- 26.4 `DeferredRegister` lacks `makeRegistry`, `getRegistry`, `create(Identifier, String)` (26.1 to 26.3 have them, `:260,269`).
- `RegisterEvent` ctor: `(ResourceKey, Registry)` up to 26.3, `(Registry)` in 26.4 (`N/registries/RegisterEvent.java:31`).
### Fabric side
| Fact | Evidence |
|---|---|
| Client: `main`, `client` in `Minecraft.<init>` before `currentThread()` | `FLM/Hooks.java:52-53`, `EntrypointPatch.java:551` |
| Server: `main` then `server`, before `server.properties` is read | `FLM/Hooks.java:63-64`, `EntrypointPatch.java:342-430` |
| Client freeze at `currentThread`, after entrypoints | `fabric-api-<v>` `client/MinecraftMixin.java:55` (26.4 `:56`) |
| Server freeze at `startTimerHackThread`, after both entrypoints | `SYNC/MainMixin.java:41` (26.4 `:40`) |
| 26.4 client registries freeze at return of `Minecraft.<init>` | `fabric-api-26.4` `MinecraftMixin.afterClientSetup` |
| Holder values are bound at `register` | `SYNC/MappedRegistryMixin.java:190` |

Jar, all four: `Minecraft.<init>` sets `instance` before `currentThread()`; `Options`, `Window` and the resource manager are
created after it. So `getInstance()` works in entrypoints, but those fields are still null.
### Mapping into Fabric
| NeoForge step | Where on Fabric |
|---|---|
| Construct mods | `main`, once `FMLLoader`, mod list and scan data exist |
| `NewRegistryEvent` | `main`; `fill()` must not refreeze the root registry |
| Unfreeze / freeze | Skip both in `main`; snapshot and bake work go after Fabric's freeze |
| `RegisterEvent` | `main` works; a mixin just before Fabric's freeze also catches later mods' `main` |
| Configs, bus start | with registration |
| `load` half, server | Mixin in server `Main` after the freeze, before `DedicatedServerSettings`; not the `server` entrypoint |
| `load` half, client | Mixin where `finish()` sits |

Setup events before the freeze would see open registries and can throw "Registry not frozen yet". Registry-sync must be a hard
dependency.
## 6. Hook points
### Friction (all four)
`IBlockExtension.getFriction(BlockState, LevelReader, BlockPos, Entity)` defaults to `getFriction()`
(`NF<v>/src/main/java/net/neoforged/neoforge/common/extensions/IBlockExtension.java:111` 26.1/26.2, `:104` 26.3, `:106` 26.4).
One wrapper on the `Block;getFriction()F` invoke (capture state and pos) fits all versions:

| Class (under `world/entity/`) | Method |
|---|---|
| `Leashable` | `static angularFriction(Entity)F` |
| `ExperienceOrb`, `item/ItemEntity` | `tick()V` (jar) |
| `LivingEntity` | `private travelInAir(Vec3)V` (`P/.../LivingEntity.java.patch` removed line 554 / 582 / 598 / 605) |
| `vehicle/boat/AbstractBoat` | `getGroundFriction()F` (jar) |

### Explosion resistance
- `getExplosionResistance(BlockState, BlockGetter, BlockPos, Explosion)`: `IBlockExtension.java:335` (26.1/26.2), `:285`, `:299`.
- Only caller: `ExplosionDamageCalculator.getBlockExplosionResistance` (`P/world/level/ExplosionDamageCalculator.java.patch:7-9`).
- 26.1 to 26.3 also make the fluid call level-sensitive; 26.4 does not.
- Subclasses that override without `super` bypass it, as on NeoForge.
### Burn time (26.1 and 26.2 only)
- `IItemExtension.getBurnTime(ItemStack, RecipeType, FuelValues)` (`IItemExtension.java:532`); the stack version fires
  `FurnaceFuelBurnTimeEvent`.
- Replace `FuelValues.burnDuration` in `AbstractFurnaceBlockEntity.getBurnDuration`, and `isFuel` in its `canPlaceItem` and in
  `AbstractFurnaceMenu.isFuel`. 26.2's menu derives the recipe type from `recipeBookType`.
- Also required: replace `FuelValues.vanillaBurnTimes` with `DataMapHooks.populateFuelValues` at both `MinecraftServer` sites
  (`P/server/MinecraftServer.java.patch:19-20,221-222`; `neoforge-26.1` `DataMapHooks.java:72`), and update the client's values
  after sync (`ClientPacketListener`). The default `getBurnTime` reads `FuelValues`, so without this data-map fuels burn 0.
- 26.3/26.4: fuel is the `COOKING_FUEL` data component; no `getBurnTime` or event
  (`P/world/level/block/entity/AbstractFurnaceBlockEntity.java.patch:63-72`).
### Server lifecycle (same placement in all four)
- `MinecraftServer.runServer`: Started before `nextTickTimeNanos = Util.getNanos()`; Stopping after the run loop (not on the crash
  path); Stopped in `finally` before `onServerExit`.
- `DedicatedServer`, `IntegratedServer`, `GameTestServer` `initServer`: AboutToStart before `loadLevel`; Starting at the end
  (integrated: after `saveEverything`).
### Event post sites
| Event | Site |
|---|---|
| `EntityJoinLevelEvent` (inline) | HEAD of `ServerLevel.addPlayer`, `ClientLevel.addEntity`, entity section `addEntity` |
| `ServerTickEvent` | `MinecraftServer.tickServer`: after `tickCount++`, and at the end |
| `LevelTickEvent` | around `level.tick` in `tickChildren` (`protected`, jar) and in `Minecraft.tick` |
| `ClientTickEvent` | `Minecraft.tick` start and end, only if `gameLoadFinished` |
| `RegisterCommandsEvent` | before `setConsumer` in the `Commands` ctor; 26.4: end of `registerVanillaCommands` |
| `...RightClickBlock` | `ServerPlayerGameMode.useItemOn`, `MultiPlayerGameMode.performUseItemOn`, before spectator branch |
| `BreakBlockEvent` (no `BlockEvent.BreakEvent`) | `CommonHooks.fireBlockBreak` at `destroyBlock` HEAD (`:617/616/622/606`) |

- Also call `entity.onAddedToLevel()` in all four lines: end of `ClientLevel.addEntity`, two places in `ServerLevel`, three in
  `PersistentEntitySectionManager` (`P/client/multiplayer/ClientLevel.java.patch:72/84/90/90`).
- Full parity needs more than cancel: `RightClickBlock` TriStates are honoured later; a `BreakBlockEvent` can be un-cancelled.
- `CreativeModeTab.buildContents` posts `BuildCreativeModeTabContentsEvent` (`P/world/item/CreativeModeTab.java.patch:75`);
  `Output` and `TabVisibility` are made public (`NF26.3/src/main/resources/META-INF/accesstransformer.cfg:223-224`).
### Injected interfaces
`NF<v>/src/main/resources/META-INF/injected-interfaces.json`: 110/111/118/160 classes (111/112/119/161 entries); only `ItemStack`
has two. It is a build input, so we add the interfaces at runtime ourselves. `Holder`, `Level`, `BlockEntity` and `Entity`
extension interfaces come from this file in all four lines, not from patches.
## 7. Mod metadata, jar-in-jar, access transformers
Paths below: `fml-src/11.0.15/net/neoforged/fml/loading/`. Metadata, jar-in-jar and sorting are otherwise the same in all four.
### neoforge.mods.toml
- `license` and `[[mods]]` required (`moddiscovery/ModFileInfo.java:46-79`). No `modLoader` means `javafml`.
- `modId` `^(?=.{2,64}$)[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)*$`; `namespace` defaults to it; `version` defaults to `1` and must
  match `^\d+.*` (`ModInfo.java:31-108`). Only `version` is substituted.
- `loaderVersion` needs `modLoader`; `[[accessTransformers]]` needs `file`; a missing `enumExtensions` file is an error.
- Also: `showAsResourcePack`, `showAsDataPack`, `services`, `properties`, `features`, `modproperties`, `[[dependencies.<id>]]`.
- `${file.jarVersion}` is `Implementation-Version`, else `0.0NONE`, which satisfies any range.
- Dependency `type`: REQUIRED (default), OPTIONAL (error only if present and out of range), INCOMPATIBLE, DISCOURAGED (warning).
  `side` and `ordering` are case-sensitive, `type` is not (`ModInfo.java:219-236`).
- Side filters validation only; ordering edges ignore side and type (`ModSorter.java`). Config `dependencyOverrides` edits them.
- Maven ranges: bare `1.0` matches all, `""` nothing, omitted means all; `-beta` sorts below the release.
### Jar kinds (`moddiscovery/readers/JarModsDotTomlModFileReader.java:39-70`, `NestedLibraryModReader.java:24-44`)
- With toml: type `FMLModType`, default MOD. Without toml but `FMLModType`: no mods. Nested with neither: LIBRARY.
- In `mods/` with neither: not loaded, warning. LIBRARY goes to the plugin class loader; MOD and GAMELIBRARY to the game.
- Early-service jars list locators, readers or window providers in `META-INF/services` (`EarlyServiceDiscovery.java:38-43`).
- Same first mod id: newest wins silently. A clash on a later id is `duplicate_mod`.
### Jar-in-jar (jar: JarJarSelector 0.5.3, same as 0.5.0)
- `META-INF/jarjar/metadata.json`: `jars[]` of `identifier{group,artifact}`, `version{range,artifactVersion}`, `path`.
- One candidate per group:artifact skips the range check. Several: intersect ranges, take the recommended version or the first
  match in hash order, not the highest. No overlap is an error. Picking the highest is safe and deterministic.
- A selected jar matching an already loaded file is dropped, even if the loaded one is older.
### Access transformers (jar: at-parser 11.0.2)
- `META-INF/accesstransformer.cfg` applies only if no `[[accessTransformers]]` are listed. Listed but missing files are skipped.
- Line: `public|protected|default|private[+f|-f] dotted.Class [field | name(desc)ret | * | *()]`; `#` comments.
- Merge takes the most open access; `+f` with `-f` throws. Parse errors abort startup.
- javafml/minecraft loader version: 11.0 (26.1, 26.2), 12.0 (26.3), 13.0 (26.4). Report the running build versions.
## 8. What a mixin cannot express
### Superclass changes (all four lines)
- `Level`, `BlockEntity`, `Entity` extend `AttachmentHolder` (`P/world/level/Level.java.patch:7-8`, `P/.../Entity.java.patch:7`).
- `MappedRegistry` extends `BaseMappedRegistry` (`P/core/MappedRegistry.java.patch:8`).
- `EnderDragonPart` extends `PartEntity`; `SimplePreparableReloadListener` extends `ContextAwareReloadListener`.
- `EntityRenderState`, `MapRenderState` and its decoration state, `LevelRenderState` (26.3+ also `PlayerRenderState`) extend
  `BaseRenderState`.
- These need an ASM step or an interface-based substitute: mods may cast to or call through the supertypes.
### Sealed `Holder`
- Jar: `net.minecraft.core.Holder` is sealed to `Direct` and `Reference` in 26.2, 26.3 and 26.4, not in 26.1.2.
- NeoForge 26.2 unseals it (`neoforge-26.2/patches/net/minecraft/core/Holder.java.patch:7-9`), and its `DeferredHolder` implements
  `Holder` (`.../registries/DeferredHolder.java:33`). On 26.2 we must strip `PermittedSubclasses` before `DeferredHolder` loads,
  or the JVM rejects it (inferred from JVM rules). A normal mixin cannot do this.
- 26.3/26.4: `DeferredHolder extends Holder.Reference` (`:32`), so no unsealing. The `Reference` constructor is `protected`, so
  that subclass needs no widener (jar, all four).
- All versions need key-based `Reference.equals/hashCode` and `Registry.safeCastToReference` using `getDelegate`
  (`P/core/Holder.java.patch`, `Registry.java.patch`), or maps and codecs treat entries as unregistered.
### `initCache` timing
- Registry-sync runs `state.initCache()` during `register` (`SYNC/BlocksMixin.java:37`, 26.4 `:39`).
- NeoForge defers it to freeze because state code may read other registries (`N/registries/NeoForgeRegistryCallbacks.java:57-64`).
  A shape calling a not-yet-registered `DeferredHolder` then throws.
- We must defer `initCache` for blocks registered through `RegisterEvent` to just before the freeze.
- NeoForge also fills the flower-pot table there (`:75-76`); registry-sync does not. `BY_BLOCK` and state ids are covered by
  registry-sync.
## 9. Open questions
| Question | Status |
|---|---|
| Does class-tweaker 0.2 (Loader 0.18.x) inject at runtime, and lack `extend-enum`? | UNVERIFIED |
| First Loader release with the `renderpearl`/`math`/`realmsclient` prefixes | UNVERIFIED |
| Do 0.19.0 to 0.19.4 bundle MixinExtras 0.5.5? Is its mod id `mixinextras`, and does it self-initialise? | UNVERIFIED |
| Do concrete generic arguments work in `inject-interface`? | UNVERIFIED |
| Jar contents and vanilla libraries for 26.1.2, 26.2, 26.4 (checked for 26.3 only) | UNVERIFIED |
| FML early-window code links without earlydisplay; third-party language loaders work with an empty `ModuleLayer` | UNVERIFIED |
| No third-party mod plugin uses `FMLMixinService` | UNVERIFIED |
| A jar-in-jar entry without `identifier` or `version`; production `minecraft` mod info from the patched jar's toml | UNVERIFIED |
