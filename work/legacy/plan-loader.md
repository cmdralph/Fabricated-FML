# Forge 1.20.1 backend: start-up

Design only. Nothing was run. Scope: from Fabric Loader's hand-over to a running menu or server.
`WT` = this worktree. `FORGE` = `.refs/forge-1.20.1`. Runtime code goes to `forge/src/runtime`, the guard to `forge/src/main`.

## 1. The main difference from 26.x
- 26.x runs NeoForge's loading from a Fabric entrypoint and mixins (`Lifecycle`, `ClientLifecycle`).
- 1.20.1 needs neither. Forge's own calls arrive with the generated hooks, at Forge's own places.
- So Forge's `ClientModLoader`, `ServerModLoader`, `ServerLifecycleHooks`, `ModLoader` and `ModList` run unchanged.

| Order | Client | Server |
|---|---|---|
| 1 | Bridge: translate, add the runtime jar, set `LaunchState` | same |
| 2 | Mixin plugins of mods may ask FML for paths and the mod list | same |
| 3 | Fabric `main`, `client` entrypoints, early in `Minecraft.<init>` | Fabric `main`, `server` entrypoints in `Main` |
| 4 | Hook: `ClientModLoader.begin`: mods are made, `RegisterEvent` | Hook: `ServerModLoader.load`: all stages, ends in `FREEZE_DATA` |
| 5 | `run()`: Fabric freezes registries | `Main` loads data packs |
| 6 | First reload: configs, setup, `FREEZE_DATA`, `NETWORK_LOCK` | `runServer`: Fabric freezes. Then server configs, server events |

- Forge's gather cannot run from Fabric's client entrypoint. It needs the resource manager, which does not exist yet.
- Both sides register before Fabric freezes. The client's `FREEZE_DATA` comes after that freeze. The server's comes before it.

## 2. Decisions
| Topic | Choice |
|---|---|
| Lifecycle | Generated hooks, marked `always`. A hook that a Fabric mixin would force out stops the launch and names the mod |
| `FMLLoader` | Our class with Forge's static methods. Builds everything on first use from `LaunchState` |
| Early callers | `FMLPaths` and `LoadingModList` must work before any hook. Replace both with copies that fill themselves |
| Mod files | Forge's `ModFile`, `ModFileInfo`, `ModsTomlReader`, `Scanner`, `ModSorter`, over the **translated** jar |
| Other entries | `minecraft`: our `MinecraftFile`. `forge`: the runtime jar's `mods.toml`. Fabric mods: one class-less file |
| Order | Keep `LaunchState`'s order. Forge's `UniqueModListBuilder` mixes it through a hash map |
| `SecureJar` | Keep the published interface. Write only `impl/Jar` over a zip file system |
| modlauncher | Keep `api` and `Environment`. Write a small `Launcher` |
| Modules | Redirect `ServiceLoader.load(ModuleLayer,..)`, `ModuleLayer.findModule`, `Class.forName(Module,..)` to `Layers` |
| Languages | Built-ins at the versions in `platform.json`. Others made by `LanguageInstances`, with stand-ins |
| EventBus | Empty replacement `ModLauncherFactory`. Redirect the context loader call to the game's loader |
| SRG names | `getNameFunction("srg")` answers from `names.txt`. `ObfuscationReflectionHelper` looks up by owner |
| Window | `Window`'s two changes stay the game's. A small `ImmediateWindowHandler` calls `NoVizFallback` |
| Configs, `DistExecutor`, threads, screens | Published as they are |
| Failures | Redirect `CrashReportExtender.dumpModLoadingCrashReport` to record `LateFailures` first |
| Update checks | Published as they are, as on 26.x. `versionCheck=false` in `fml.toml` turns them off |
| World guard | Port `neoforge/src/main`'s guard. The mixin targets differ on 1.20.1 |

Notes on the choices:
- `ModFileInfo.moduleName` is the mod id (`ModFileInfo.java:216`). `findModule` answers with the game loader's unnamed module.
- `ModFileInfo`'s first constructor adds the language from `modLoader`, so class-less files get a `minecraft` container.
- Give each Fabric mod entry `displayTest="IGNORE_ALL_VERSION"`, so it is never demanded of the other side.
- `FMLEnvironment`: `dist` from the launch, `naming` `srg`, `production` true. Handler names `forgeclient`, `forgeserver`.
- `FMLLoader.getGameLayer` is `ModuleLayer.empty()`. `ModLoader` reads the static `backgroundScanHandler`: build sets it.
- `EventBus` picks `ModLauncherFactory` when `useModLauncher()` was called. `javafml` and Kotlin for Forge call it.
- `ASMClassLoader.loadClass` uses the thread's context loader. Common pool threads have another one.
- A redirect covers the whole runtime jar. Both reflection and context loader redirects are safe for every such call there.
- An SRG name with several targets is left unchanged by the by-name function, so the owner-aware lookup sees it.
- Of the names table, 189 SRG names have an owner whose target differs from the default.
- Crash reports: `CrashReportAnalyser` asks a module for packages. Redirect `Module.getPackages` to an empty set.
  Mods are then only suspected through mixins. List it in `LIMITS.md`.
- Mod resource packs (`ResourcePackLoader`) and server languages (`LanguageHook`) read through the `ModFile`: no change.
- Not carried over: `LanguageMixin`, `LanguageHookMixin`, the enum plugin. Forge behaves the same without them.

## 3. Rejected
| Instead of | Why not |
|---|---|
| Entrypoint plus lifecycle mixins, as 26.x | Would move Forge's calls and need the generated ones redirected away |
| Publishing `securejarhandler`'s `Jar` | Its static setup needs a union file system from the boot loader (`runtime.md`) |
| Our own mod file model | Mods cast to and call Forge's `ModFileInfo`, `ModFile`, `LoadingModList` |
| Original jars for `ModFile`, as 26.x | They hold SRG names. Mods read class bytes and scan data from the file |
| Building the mod list in a mixin plugin of ours | Order against mods' plugins is not known |
| Redirecting mods' `getDeclaredField` | Per-jar work for what the renaming stage and `ObfuscationReflectionHelper` cover |

## 4. Files (about 1,700 lines)
| File (under `forge/`) | Follows | Lines |
|---|---|---|
| `src/runtime/java/net/minecraftforge/fml/loading/FMLLoader.java` | neoforge `FMLLoader` | 180 |
| `.../fml/loading/LoadingModList.java` (lazy `get`) | Forge's class | 190 |
| `.../fml/loading/FMLPaths.java` (static setup, then `FMLConfig.load`) | Forge's class | 100 |
| `.../fml/loading/LanguageLoadingProvider.java` | Forge's, neoforge `LanguageLoaders` | 110 |
| `.../fml/loading/UniqueModListBuilder.java` | neoforge `UniqueModListBuilder` | 30 |
| `.../fml/loading/ImmediateWindowHandler.java` | `NoVizFallback` | 40 |
| `.../fml/loading/moddiscovery/{FabricMods,MinecraftFile}.java` | neoforge's two | 90 |
| `.../fml/loading/moddiscovery/JarProvider.java` (opens a jar, walks it) | Forge `AbstractModProvider` | 70 |
| `src/runtime/java/cpw/mods/jarhandling/impl/Jar.java` | securejarhandler's surface | 170 |
| `src/runtime/java/cpw/mods/modlauncher/Launcher.java` | modlauncher's surface | 60 |
| `src/runtime/java/net/minecraftforge/eventbus/ModLauncherFactory.java` | eventbus's surface | 15 |
| `src/runtime/java/.../fabricatedfml/forge/Layers.java` | neoforge `Layers` | 60 |
| `.../forge/Languages.java` | neoforge `LanguageLoaders` | 110 |
| `.../forge/LoadingFailures.java` | neoforge `LoadingFailures` | 40 |
| `.../forge/SrgReflection.java` | `Names.field`, `Names.method` | 60 |
| `runtime.rules` | `neoforge/runtime.rules` | 40 |
| `hooks.rules` (add `always` and window `game` lines) | `neoforge/hooks.rules` | 15 |
| `src/main/.../guard/*`, `guard/mixin/*` | neoforge guard | 250 |

## 5. What the pinned mods do (47 of 50; the three Fabric bridges left out)
| Use | Mods |
|---|---|
| `addListener` on the event bus / `@SubscribeEvent` registration | 34 / 29 |
| `FMLPaths.get` / `FMLEnvironment.dist` | 21 / 13 |
| `LoadingModList` anywhere / `ModList.get` | 11 / 28 |
| Configs: common / client / server | 29 / 20 / 13 |
| `ObfuscationReflectionHelper` field / method | 5 / 4 |
| `DistExecutor.unsafeRunWhenOn` / `runForDist` | 12 / 7 |
| `SecureJar` (`tacz`), `Launcher.INSTANCE` (`quark`) | 1 each |
| `useModLauncher`, `findModule`, `Class.forName(Module)` (Kotlin for Forge only) | 1 |

## 6. Order of work
| Step | Done when |
|---|---|
| 1. Spikes (section 9) 1 to 3 | Each has a written answer |
| 2. `FMLPaths`, `FMLLoader`, mod files, `Jar` | Unit test lists fixture jars in launch order, with scan data. A bad `mods.toml` is reported |
| 3. `Layers`, languages, EventBus | Fixture mod is constructed and gets events from a worker thread. A broken language leaves the others |
| 4. Hook rules and the required-hook stop | Hook list holds the lifecycle calls. A clashing fixture mixin stops the launch with its name |
| 5. Names and reflection | Test reads a field whose SRG target depends on the owner. A missing one still throws |
| 6. Failures and guard | A throwing mod shows the error screen and is in the report. An old world asks first |
| 7. Game runs and corpus | Menu and server with the fixture mods, then `ci/corpus/1.20.1.json` |

## 7. Needed from the other areas
- **build:** runtime jar of fmlcore, javafml, lowcodefml, mclanguage, forgespi, eventbus without its `service` package,
  the fmlloader classes and the patched universal jar. Merge `META-INF/services`. Keep its `mods.toml`.
  Run `ForgePasses` on it. Add night-config, maven-artifact, typetools, modlauncher `api` and `Environment`,
  and the `cpw.mods.jarhandling` interface. `names.txt` at `fabricated-fml/names.txt`. `NOTICE` entries.
- **loader:** `LaunchState` gives the translated jar of each mod (today `Launch.java` puts the original).
  The jar keeps `mods.toml` and its manifest. `platform.json` redirects for language jars, to `forge.Layers`.
  A way to mark a hook as required, checked at launch.
- **registries:** `GameData` unfreeze, register and freeze work whether Fabric froze before (client) or after (server).
- **network:** server config sync, client default server configs, ping and handshake lists with Fabric mods in `ModList`.
- **client:** `ForgeGui`, `initClientHooks`, order of mod resource packs against Fabric API's.
- **needs:** which Fabric API mixins meet a lifecycle hook (`class_310`, `class_2477`, `MinecraftServer`).

## 8. Risks
- A lifecycle method left as the game's would load no mods and say nothing. Hence the required mark.
- Fabric's resource loader mixes into `Language.loadDefault`, which Forge also changes.
- typetools 0.6.3 resolves lambda listeners by JDK internals. Forge starts with `--add-opens` flags that we lack.
- Our `Jar` may differ in signers, paths or URIs from the real one.
- Replaced classes (`LoadingModList`, `FMLPaths`) must be updated if the Forge pin moves.
- Licences of securejarhandler and modlauncher are not in their jars. Check before copying any line.

## 9. Spikes, before the code
1. Client and server with generated hooks: do Forge's calls run, and where against Fabric's entrypoints and freeze?
2. On Knot with Java 17: `register`, `addListener(lambda)` and `addGenericListener` from a worker thread.
3. Fabric API 0.92.13 with the hooks in `Minecraft`, `Language`, `MinecraftServer`: does every mixin apply?
4. A mixin plugin that calls `FMLPaths` and `LoadingModList` in `onLoad`: does the lazy build work that early?
5. Kotlin for Forge loads and its mod is constructed.

## 10. Unverified, and where the brief was wrong
- No game, no build. The hooks have never been applied at run time.
- World guard targets on 1.20.1 (`WorldOpenFlows`, `EditWorldScreen`, server `Main`).
- That every `FMLPaths` and `LoadingModList` use comes after `LaunchState` is set.
- Fabric API 0.92.13 is not in the Gradle cache. It was read from the main checkout's `.cache/mods`.
