# Forge 47.4.32 runtime on Fabric 1.20.1: what has to be supplied

Read-only study. Nothing was built or run, so every "would work" below is untested.

Paths used below:
- `F/` = `.refs/forge-1.20.1` (commit ff5a886)
- `M/` = `F/src/main/java/net/minecraftforge`
- `FL/` = `F/fmlloader/src/main/java/net/minecraftforge/fml/loading`
- `FC/` = `F/fmlcore/src/main/java/net/minecraftforge/fml`
- Jars: `.claude/worktrees/agent-a8bad65fdf13fe9be/.cache/platform/forge-47.4.32-client/libraries` and `.refs/bin/forge-47-universal.jar`

"Sample" means 53 jars from the 26.x corpus cache that are built for 1.20.1 (they use SRG names). It is not the pinned legacy corpus.

## 1. The published jars

Facts (read from the class files):
- All jars are Java 17 class files (major 61). The event bus is major 60.
- fmlcore (77 classes), javafmllanguage (8), lowcodelanguage (3), mclanguage (3), forgespi (34), eventbus (42) and fmlloader (126) name no `net/minecraft` class at all. They need no renaming.
- The universal jar (1169 classes) has SRG member references in 435 classes. It needs class names (Mojang to Intermediary) and members (SRG to Intermediary).
- Its string constants that need renaming are few: six pairs of class names in `M/registries/ObjectHolderRegistry.java:111-118` (Blocks, Items, Enchantments, MobEffects, ParticleTypes, SoundEvents) and SRG field names in `ForgeLootTableProvider` (data generation only).
- The universal jar also uses `LamdbaExceptionUtils` and a log4j converter from modlauncher, early-display classes, several fmlloader classes, forgespi, and jline with terminalconsole (server console).
- `forge-client.jar` is the whole patched game (1442 classes). It must never ship. It is only an input for generating hooks, as on 26.x.
- Forge ships 662 patch files, its own access transformer (456 lines) and four coremod scripts.

Verdict:

| Jar | Use after renaming? |
|---|---|
| universal | Yes, with drop and redirect rules and the replacements in sections 6 and 8 |
| fmlcore | Yes, redirect two ServiceLoader calls, `ObfuscationReflectionHelper`, and mod container lookups |
| javafmllanguage | Yes, redirect the module lookup in `FMLModContainer.java:50` |
| lowcodelanguage, mclanguage, forgespi | Yes, as they are |
| eventbus | Yes, redirect `useModLauncher`. Its ModLauncher service never runs |
| fmlloader | Partly: replace `FMLLoader`, `LanguageLoadingProvider`, `ImmediateWindowHandler` and discovery. Drop launch targets and log4j setup |
| coremods, accesstransformers, modlauncher, securejarhandler, fmlearlydisplay, mixin | No. Do their work ahead of time or supply a small replacement |

## 2. Loader and the ModLauncher world

Facts:
- `securejarhandler` cannot start under Fabric without JVM flags. `cpw.mods.jarhandling.impl.Jar` looks for `UnionFileSystemProvider` in `FileSystemProvider.installedProviders()` in its static block and throws if absent. `UnionFileSystem` reflects on `MethodHandles.Lookup.IMPL_LOOKUP`. `SecureJarVerifier` needs `--add-opens`. The Forge launch profile passes those flags.
- `IModFile` and `ModFile` expose `SecureJar` (`FL/moddiscovery/ModFile.java:100,204`). Sample mods call `SecureJar.from` (tacz) and `SecureJar.getRootPath` (Patchouli).
- Three more sample mods use modlauncher API: Quark (`Launcher.INSTANCE.environment()`, naming), embeddium (`findModuleLayerManager`, GAME layer), radium (`INameMappingService.Domain`).
- `JarVersionLookupHandler` reads the Java package's implementation version (`FL/JarVersionLookupHandler.java:14-30`). Fabric's Knot loader defines packages with all version fields null (`KnotClassDelegate.java:362`, fabric-loader reference clone).
- `FL/LanguageLoadingProvider.java:79-102` finds providers through the ModLauncher PLUGIN layer and takes each provider's version from that lookup. Under Knot the version would be null, so `loaderVersion="[47,)"` cannot be checked.
- `ForgeVersion` falls back to `FMLLoader.versionInfo()` (`M/versions/forge/ForgeVersion.java:29-33`), so it is safe.
- `ModStateManager.java:24` and `Bindings.java:26` call `ServiceLoader.load(ModuleLayer, ..)`, which finds nothing on the Knot class path.
- The runtime calls these `FMLLoader` members: backgroundScanHandler, getGameLayer, getGamePath, getLanguageLoadingProvider, getLaunchHandler, getLauncherInfo, getLoadingModList, getNameFunction, getNaming, isProduction, launcherHandlerName, modLauncherModList, versionInfo (plus getDist through `FMLEnvironment`).
- On real Forge the naming is `srg` and production is true (`FL/targets/CommonClientLaunchHandler.java:20-21`).

Must build:
- A replacement `FMLLoader` (the 26.x one is 208 lines) and a language provider list with a fixed version 47.
- Discovery that builds `ModFileInfo` for translated jars, plus `minecraft` and `forge` entries. The 26.x `FabricMods` and `MinecraftFile` classes are the model.
- Our own `SecureJar` over zipfs, including `SecureJar.from`, and a small `cpw.mods.modlauncher` API surface.
- Scan data (annotations) read from the translated bytes. `FL/moddiscovery/Scanner` is ASM only and can be reused.
- Bundle night-config and maven-artifact, as `neoforge.gradle:75-77` does.
- Skip jarjar'd `mixinextras-forge` (13 sample mods). Loader 0.20.1 already contains `mixinextras-fabric-0.5.5`.

## 3. EventBus 6

Facts (javap of eventbus 6.2.33):
- The engine skips `net.minecraft`, `com.mojang` and default-package classes. For others it runs `EventSubclassTransformer`, then `EventAccessTransformer`.
- `EventAccessTransformer`: makes each `@SubscribeEvent` method and its class public and rejects private ones. This is required, because registration uses `getMethods()` and generated listener classes live in a child loader.
- `EventSubclassTransformer`: gives each event subclass a static `LISTENER_LIST`, `getListenerList()`, and `isCancelable`/`hasResult` overrides from `@Cancelable` and `@HasResult`. On `Event` itself it makes the two methods return false.
- Without that transform the bus still works: `Event.getListenerList()` builds lists per class through `EventListenerHelper`, and `isCancelable` walks annotations. It costs a map lookup on every post.
- Registered event classes need a public no-argument constructor either way.
- `FMLModContainer` and `MinecraftForge.EVENT_BUS` call `useModLauncher()`. That factory needs `cpw` `Launcher`. The default `ClassLoaderFactory` does not.
- `ClassLoaderFactory$ASMClassLoader` resolves through the thread context class loader.
- `addListener(Consumer)` finds the event type with typetools.

Ahead of time: apply both transforms to mod classes and the universal jar. Apply the access change to every mod. The subclass transform needs the class hierarchy, which translation already has.
Replacement: redirect `useModLauncher` to the default factory.
Risk: a listener registered on a thread whose context loader is not Knot would fail to load.

## 4. Transformers Forge registers itself

`fmlloader` lists launch plugins: log4j fix, `RuntimeDistCleaner`, `RuntimeEnumExtender`, `ObjectHolderDefinalize`, `CapabilityTokenSubclass`.

### Coremod scripts (`F/src/main/resources/coremods`, identical in the jar)

1. `field_to_method.js`: redirects reads of private fields to getters. Biome `f_47437_`, `f_47443_` (modified climate and effects); Structure `f_226555_`; MobEffectInstance `f_19502_` to `m_19544_`; LiquidBlock `f_54689_` and BucketItem `f_40687_` to `getFluid`; StairBlock `f_56858_`, `f_56859_`; FlowerPotBlock `f_53525_` to `m_53560_`; ItemStack `f_41589_` to `m_41720_`. All getters exist in the patched jar. Methods with the getter's descriptor are left alone.
2. `field_to_instanceof.js`: its data file is `{}`. It does nothing.
3. `method_redirector.js` with `finalize_spawn_targets.json`: replaces `Mob.m_6518_` (finalizeSpawn) calls with `ForgeEventFactory.onFinalizeSpawn` in 22 vanilla classes. Only 13 of them are in the binpatched jar, so the other 9 are invisible to a diff of the patched jar.
4. `add_bouncer_method.js`: targets a 1.16 class name that 1.20.1 does not have. Dead.

Ahead of time: the hook generator must apply scripts 1 and 3 to the patched classes before diffing (or write them as hand mixins). Nothing to do in mod jars.
Mod coremods (`META-INF/coremods.json`): none in the sample. Report as unsupported (architecture point 13).

### Java transformers

- `CapabilityTokenSubclass` (`fmlloader/.../common/asm`): each direct subclass of `CapabilityToken` gets `getType()` returning the type argument's internal name from its signature; the base method loses `final`. Apply at translation, after renaming signatures, to mods (17 of 53) and the universal jar. Without it `getType` throws.
- `ObjectHolderDefinalize`: removes `final` from `@ObjectHolder` fields and from all fields of six vanilla registry classes. Mod fields: strip at translation (0 sample mods use it). Vanilla: `ObjectHolderRef` throws on a final field, so either widen them with a class tweaker or empty the vanilla list (only useful with registry overrides).
- `RuntimeEnumExtender`: rewrites the static `create(String, ..)` methods of `IExtensibleEnum` enums to add a value at run time. Twelve vanilla enums get them from patches: RecipeBookCategories, ArmPose, MobCategory, SpawnPlacements.Type, RaiderType, RecipeBookType, FireworkRocketItem.Shape, ItemDisplayContext, Rarity, EnchantmentCategory, GrassColorModifier, BlockPathTypes. 11 sample mods call `create`. There is no declaration file as NeoForge has. Ours: a mixin plugin adds `create` and applies the same rewrite to the vanilla enums (the 26.x `EnumPlugin` is the model). Mod enums are rewritten at translation.
- `RuntimeDistCleaner` (`FL/RuntimeDistCleaner.java`): removes `@OnlyIn` members, their lambdas and `@OnlyIn(_interface)` interfaces for the other side. Required at translation (35 of 53 mods). The cache key already needs the side.
- Access transformers (39 of 53 mods, and Forge's own): turn into class tweaker entries with renamed members.

### Reflection by SRG name

- `ObfuscationReflectionHelper` asks `FMLLoader.getNameFunction("srg")` (about lines 47-58) and otherwise passes the name through. It must map SRG to Intermediary from a shipped table (11 sample mods use it).
- 9 sample mods hold SRG names as string constants; one of them does not use the helper. Rewrite such constants at translation, or report.
- Keep `FMLEnvironment.naming` = `srg` so mods take their production path.

## 5. Capabilities

Facts:
- Patches make `Entity`, `ItemStack`, `Level` and `BlockEntity` extend `CapabilityProvider`. `LevelChunk` holds a `CapabilityProvider.AsField` (`LevelChunk.java.patch:111`). `EnderDragonPart` extends `PartEntity`.
- Gathering posts `AttachCapabilitiesEvent`; saving and loading call `serializeCaps` and `deserializeCaps` from patched methods.
- `CapabilityManager.injectCapabilities` finds `@AutoRegisterCapability` in scan data (`M/common/capabilities/CapabilityManager.java:64`).
- 79 game classes gain a Forge interface.

Must build: the superclass changes and interfaces from the hook generator, with the save and tick calls. The API classes are reused. Capabilities have no equivalent in Fabric Loader or Fabric API; bridging to Fabric transfer lookups is extra work and should be its own task.
Cannot be left out: of 55 sample jars, 22 use `ForgeCapabilities` and 28 use `LazyOptional`.

## 6. Registries

Facts:
- `BuiltInRegistries.java.patch` creates about 40 vanilla registries as `NamespacedWrapper`, a `MappedRegistry` subclass whose storage is a `ForgeRegistry` (1008 lines).
- `GameData` also owns the block state id map, the block-item map and the POI state map (`GameData.java:188-217`).
- Order: `vanillaSnapshot` at end of bootstrap (`GameData.java:221`), `unfreezeData` (238), `RegisterEvent` per registry then object holders (306), `freezeData` (243), revert to frozen when an integrated server stops.
- `DeferredRegister`, `RegistryObject` and `ForgeRegistries` go through `RegistryManager`.
- 42 of 55 sample jars use `IForgeRegistry`, 2 use the `ForgeRegistry` class.

Opinion: do not use the published registry core. Swapping vanilla registry instances would bypass Fabric mods' `MappedRegistry` mixins and Fabric API's registry sync. Replace `RegistryManager`, `ForgeRegistry` and `GameData` with our own `IForgeRegistry` over the vanilla registries, plus separate storage for Forge-only and mod registries (tags, snapshots, callbacks, `NewRegistryEvent`, datapack registries).
Leave out with a note: a mod replacing a vanilla entry (override), locked or dummy registry features. `MissingMappingsEvent` (3 mods) needs a decision.
World data: Forge writes id snapshots into `level.dat` under `fml.Registries` (`M/common/ForgeHooks.java:1255-1380`). Opening a world from real Forge needs that read. Until then the world guard should refuse or warn.

## 7. Networking and handshake

Facts:
- `FMLNETVERSION` 3 (`FML3`). Channels `fml:handshake`, `fml:play`, `fml:loginwrapper`, `minecraft:register`/`unregister`.
- The client appends `\0FML3\0` to the handshake host name. The server rejects a wrong version, and rejects a vanilla client when some channel does not accept one (`ServerLifecycleHooks.java:152-175`).
- During login the server sends mod list, registry snapshots, server configs and mod data through custom query packets, one per tick, and waits for replies (`HandshakeHandler.tickServer`, `LoginWrapper`).
- Messages: acknowledge 99, mod list 1, reply 2, registry 3, config 4, mod data 5, mismatch 6; play: spawn entity 0, open container 1.
- Patches make the four custom payload and query packets implement `ICustomPacket`, add a NEGOTIATING login state, and add `forgeData` to the server list status (`ServerStatus.java.patch`).
- Without a Forge server, the client loads default server configs (`ConfigTracker.loadDefaultServerConfigs`).
- `NetworkRegistry.lock` runs at the end of loading (`NetworkRegistry.java:295`).
- 32 of 53 sample mods use `SimpleChannel` or `NetworkRegistry`, 22 use `NetworkHooks`.

Reuse: `SimpleChannel`, `EventNetworkChannel`, `NetworkRegistry`, the handshake classes and `ServerStatusPing` after renaming.
Must build: mixins for the handshake packet, login state, custom packet dispatch and the four interfaces; registry and tag parts rewired to section 6; coexistence with Fabric API, which also handles login queries and `minecraft:register` (not checked for 1.20.1).
Decide: whether a Fabric client with this mod must join a real Forge server. If yes, keep the wire format and apply its registry snapshot to vanilla registries.

## 8. Loading stages and threads

Stages (`fmlcommon/.../core/ModStateProvider.java`, `M/common/ForgeStatesProvider.java`):
- Gather: validate, construct (parallel), create registries, object holders, inject capabilities, unfreeze, register.
- Load: client and common configs, common setup, sided setup.
- Complete: enqueue IMC, process IMC, complete, freeze, lock network.

Threads:
- Parallel work runs in a `ForkJoinPool` named `modloading-worker-N` with the caller's context loader (`ModWorkManager.java:94-108`). `enqueueWork` queues run on the sync thread after each parallel stage (`ParallelTransition`).
- Client: `ClientModLoader.begin` inside `Minecraft.<init>` runs gather; load runs during the first resource reload; complete runs after it; the overlay's finish starts `MinecraftForge.EVENT_BUS` or shows errors (`ClientModLoader.java:58-135`).
- Server: all three run in `server/Main` before server settings are read.
- `EffectiveSide.get()` answers SERVER only for threads in `SidedThreadGroups.SERVER`. Patches create the server thread, user authenticator and Netty server loops in that group (`MinecraftServer`, `ServerLoginPacketListenerImpl`, `ServerConnectionListener` patches). Without mixins there, every server thread reports CLIENT.

Must build: `Minecraft` and `Main` mixins (26.x `lifecycle` mixins are the model), freeze handling against Fabric (26.x `Registration` is the model), the thread group mixins, `ServerLifecycleHooks` calls from server events, `LanguageLoaders`-style error capture. `DistExecutor` safety checks are skipped in production (`DistExecutor.java:235`), so they work as published.

## 9. Config files

Facts: `ConfigTracker` and `ConfigFileTypeHandler` are plain Java over night-config, with a file watcher and `defaultconfigs/` copying. `SERVER` configs live in `<world>/serverconfig` and load in `ServerLifecycleHooks.handleServerAboutToStart` (`ServerLifecycleHooks.java:74-96`). `ForgeConfigSpec` is used by 37 of 53 sample mods.
Reuse: all of it, with `FMLPaths` and `FMLConfig`. Must build only the load and unload call sites and the config sync of section 7.

## 10. Screens and overlay

- `ForgeLoadingOverlay` needs `fmlearlydisplay`'s `DisplayWindow`. Leave it and the early window out; vanilla's overlay stays. Replace `ImmediateWindowHandler` (callers use updateProgress, renderTick, getGLVersion). Note: early window settings are ignored.
- `ModListScreen`, `LoadingErrorScreen` and the mismatch screen can be used after renaming. The title and pause screen buttons come from patches and need mixins. Config screens come through `ConfigScreenHandler` (7 sample mods).
- `VersionChecker` calls mods' update URLs over HTTP (`VersionChecker.java:105-116`), started from `ForgeMod.java:477`, on by default (`FMLConfig.java:30`). Opinion: keep it off and say so, or ask the owner.
- `ForgeGui` replaces the vanilla HUD (`ForgeGui extends Gui`); 15 of 55 sample jars use it. Opinion: do not replace `Gui`, which would likely break Fabric HUD mods; fire the overlay events from mixins.
- Server console completion (jline, terminalconsole) and data generation and game tests can be dropped with a note.

## Not checked

- Nothing was run. Typetools on Knot, the event bus listener loader, and ServiceLoader redirects are untested.
- No Fabric API 1.20.1 source or jar was available: registry freeze, registry sync, login networking and HUD behaviour are unverified.
- Licences of modlauncher and securejarhandler were not read, so copying their interfaces is unverified.
- The legacy corpus is not this sample.
- `ModDiscoverer`, `ModValidator`, `ModSorter`, `ServerStatusPing` bodies and the network filters were not read in detail.
