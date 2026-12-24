# Forge 47 backend: registries and data

Design only. Names in the game are Intermediary. "F/" is `.refs/forge-1.20.1/src/main/java/net/minecraftforge/`.
"Published" means Forge's class as shipped, renamed. Counts are of the 58 pinned jars of `ci/corpus/1.20.1.json`.

## Choice in short

- Vanilla's registry objects stay as Fabric made them. Fabric API's events, sync and aliases keep working.
- Forge's registry classes stay published. One new subclass, `VanillaForgeRegistry`, is Forge's view of a vanilla registry.
- Forge's own and mods' registries stay plain `ForgeRegistry` with `NamespacedWrapper`, in the root registry.
- Fabric decides numeric ids of vanilla registries. Forge's snapshots are never applied to them.
- Registry overrides (replacing an entry) are not supported. The player is told. No pinned mod creates a
  `DeferredRegister` for `minecraft` (bytecode scan).

This differs from the "opinion" in `runtime.md` (replace `ForgeRegistry`). A subclass rewrites less and keeps tags, holders,
`DeferredRegister`, `RegistryObject` and `RegisterEvent` exactly as published.

## VanillaForgeRegistry

Made by a mixin in `RegistryManager.createRegistry` (F/registries/RegistryManager.java:116) when the name is a key of
`BuiltInRegistries.REGISTRY`. Same package as `ForgeRegistry`, which is not final (ForgeRegistry.java:106).

| What | How |
|---|---|
| reads, iteration, ids, keys, holders, delegates, codec | ask the vanilla registry; `wrapAsHolder` for delegates, so no allocation |
| `add` (register) | `Registry.register`; an existing name or a taken value fails; POI also calls `PoiTypes.registerStates` |
| `freeze`, `unfreeze`, `isLocked`, `bake`, `sync`, `copy`, `loadIds` | nothing to do, or ask the vanilla registry |
| `addAlias` | Fabric's `RemappableRegistry.addAlias`; Fabric's lookups already follow aliases (`SimpleRegistryMixin`) |
| `makeSnapshot` | names and `getId` of the vanilla registry |
| tags | a mixin on `MappedRegistry.bindTags` calls `onBindTags`; optional default tags kept by us |
| `getWrapper` | none; every caller of it is overridden |

Every method of `ForgeRegistry` that touches its private maps must be overridden. A test lists them from the published jar.
Callbacks of vanilla registries never run. Their work is vanilla's and Fabric's: state ids and `Item.BY_BLOCK`
(Fabric's `StateIdTracker`, `BlockItemTracker`), shape caches (`BlockInitTracker`). `DebugLevelSource` is not refreshed.

## Freezing and timing

`runtime.rules` sends Forge's calls of `vanillaSnapshot`, `unfreezeData`, `freezeData`, `revertTo`, `revertToFrozen` and
`injectSnapshot` to our classes. `GameData.postRegisterEvents` and `RegisterEvent` run as published.

| Point | Server | Client |
|---|---|---|
| Fabric freezes | start of `MinecraftServer.runServer` | start of `Minecraft.run` |
| gather and `RegisterEvent` | `main` entrypoint | `main` entrypoint |
| load and complete | `main` entrypoint, before the freeze | after the freeze, inside our window |

On Forge, plain vanilla registries (custom stats and the like) stay open during setup. So the client window calls Forge's
added `MappedRegistry.unfreeze()` on them before load, and `freeze()` after complete. Blocks and items stay closed, as on
Forge: vanilla's freeze has dropped the intrusive holder map. Fabric's freeze must never run while a Forge stage does.

`RegisterEvent` goes in the order of `MappedRegistry.getKnownRegistries()` (GameData.java:311). A mixin calls the added
`markKnown` in `registerMapping`, so blocks and fluids still come before items.

## Generated members and hooks

| Item | Decision |
|---|---|
| `class_7923` `<clinit>`, `method_47483` (BuiltInRegistries) | `game`: no registry is swapped |
| `class_2370` `method_40276`, `method_46744` (MappedRegistry) | `game`: Fabric binds values early; our mixin marks |
| `class_2248` `<clinit>`, `method_8389`; `class_1792` `<clinit>` | `game`: vanilla's maps; `asItem` is hot |
| `class_7477` `<clinit>`, `method_43989`, `method_43990` | `game` |
| `class_1799` `method_7909`, `method_7960` | `game`: `delegate` only serves overrides; `getItem` is hot |
| `class_7655` `method_45119` | `game`: Fabric prefixes its dynamic keys, ours among them; else twice |
| `class_7237` `method_42098`, `class_7782` `<clinit>` | `game`: Fabric's `DynamicRegistries` has the list |
| `class_7475` hooks, `class_3503` removal hooks, its `remove` members | `game` and `by-hand`: clash, see Data packs |
| `BuiltInRegistries.forge(...)` (added) | keep: never called once `<clinit>` is the game's |
| `MappedRegistry` `unfreeze`, `getKnownRegistries`, `markKnown`, `KNOWN` | keep: `GameData`, `NewRegistryEvent` use them |
| `ItemStack.delegate` | keep, filled from `builtInRegistryHolder` |

## Worlds, ids, guard

- Chunks, items and entities are saved by name. Numeric ids matter on the network only.
- Writing: published `ForgeHooks.writeAdditionalLevelSaveData` (hooked). `fml.Registries` and `fml.LoadingModList` go into
  `level.dat` as on Forge, so real Forge can open the world. Fabric writes `data/fabricRegistry.dat` beside it.
- Reading: `injectSnapshot` becomes `WorldIds.check`. It compares names only, posts `MissingMappingsEvent`, and turns
  `remap` into an alias. `fail` stops the load. `warn` and `ignore` are reported. Ids are not changed.
- A world from real Forge has no `fabricRegistry.dat`. It loads by name. Not proven (spike 3).
- World guard: `forge/src/main/.../guard`, built as on 26.x with `core/world`. Without a record file it reads
  `fml.LoadingModList`, so a world from real Forge is guarded too.

## Datapack registries and tags

- `DataPackRegistryEvent` and `DataPackRegistriesHooks` stay published. `DataPacks` hands each added registry to Fabric's
  `DynamicRegistries.register` or `registerSynced`, as on 26.x. Fabric loads and syncs them.
- `class_3505` `method_40099` (tag folders prefixed by namespace) stays hooked: it also covers Forge's static registries.
  Fabric's own injection returns early for its keys, so nothing is prefixed twice.
- `IForgeRegistry.tags()` works through the bind mixin above (12 mods). Client tags arrive by the same `bindTags`.

## Capabilities

Published classes. The superclass change of `Entity`, `ItemStack`, `Level`, `BlockEntity` and `LevelChunk`'s field are
generated. Attach, save and invalidate come from hooks (`class_1297`, `1799`, `2586`, `2818`, `2852`, `3218` are all hooked).
Vanilla container wrappers are generated members (`class_2624`, `2595`, `2609`, `1496`, `1309`, `1657`).
`CapabilityToken` types come from the core pass `CapabilityTokens`. Loading calls `CapabilityManager.injectCapabilities`.
Fabric block entities that extend a vanilla container get Forge's item handler. Fabric's Transfer API is not bridged:
Forge pipes don't see other Fabric storage, and the reverse. That is a later task, and the README has to say so.

## Data packs

| Feature (mods) | Decision |
|---|---|
| conditions (18) | published, from hooks. Key `conditions`; Fabric's `fabric:load_conditions` is separate. No mixin |
| global loot modifiers (10) | published `LootModifierManager` and hooks |
| loot pools | Fabric's loot builder reads the old pool array, Forge edits a new list. A mixin at `LootTable.freeze` copies the list to the array; freeze runs after `LootTableLoadEvent` (ForgeHooks.java:~888) |
| Fabric ingredients in JSON | broken without us: Forge's `CraftingHelper` takes every object, and Fabric's check in `entryFromJson` then throws. `IngredientMixin` reads `fabric:type` first |
| ingredients on the network | both use marker -1 and an id. Fabric's reader throws on a Forge id: ours runs first for Forge serializers. Fabric's `CustomIngredientImpl` counts as `isVanilla` |
| tag `remove` (1) | Fabric replaces the `TagFile` codec and has a `remove` of its own. Keep Fabric's removal; `TagFileMixin` also reads `remove` |
| recipe serializers | vanilla-backed registry; nothing to do |
| pack finders (6) | Fabric API serves mods' packs. `AddPackFindersEvent` is posted by loading. `ModPacks` orders, as on 26.x |
| creative tabs (22) | registry, members and hooks as generated; `BuildCreativeModeTabContentsEvent` from hooks. Paging is the client's |
| fluids (21) | Forge throws for an unknown mod fluid (ForgeHooks.java:930). `FluidTypes` by tag, as on 26.x |
| biome modifiers (13) | Fabric changes biomes in `MinecraftServer.<init>` and replaces the climate record; Forge's hooks read a copy made with the biome. Before `runModifiers`, a mixin refreshes that copy |
| structure modifiers, attributes | published; Fabric API does not replace what Forge reads |
| enum `create` (11) | `EnumPlugin` runs core's `EnumFactories` on the 12 game enums; mods' own enums are done at translation |
| `@ObjectHolder` | published; core pass `ObjectHolders` exists |

## Files

| File under `forge/` | Follows | Lines |
|---|---|---|
| `src/runtime/java/net/minecraftforge/registries/VanillaForgeRegistry.java` | `ForgeRegistry` | 350 |
| `.../forge/Registration.java` | neoforge `Registration` | 100 |
| `.../forge/WorldIds.java` | `GameData.injectSnapshot` | 150 |
| `.../forge/{DataPacks,FluidTypes,ModPacks}.java` | same names in neoforge | 150 |
| `.../forge/EnumPlugin.java`, `mixin/enums/*` | neoforge `EnumPlugin` | 180 |
| `.../forge/mixin/registries/{RegistryManager,MappedRegistry,TagManager}Mixin.java` | neoforge `mixin/network` | 150 |
| `.../forge/mixin/data/{Ingredient,TagFile,LootTable}Mixin.java` | neoforge `TagFileMixin` | 180 |
| `.../forge/mixin/{FluidMixin,PackRepositoryMixin,BiomeInfoMixin}.java` | neoforge `FluidMixin` and others | 100 |
| `src/main/java/.../guard/**` | neoforge `guard` | 250 |
| `hooks.rules`, `runtime.rules`, `by-hand.txt` | neoforge's files | 45 |

## Order, and what proves each step

1. Rules. The generators run; the listing shows each rule used and no lost call without a reason.
2. Registries. A Forge and a Fabric test mod each add a block, item and POI. Both are in `ForgeRegistries` and
   `BuiltInRegistries` with different ids; a `RegistryObject` is filled; a stat registers in setup on the client.
3. Forge and datapack registries, tags. A mod registry, a datapack entry reaching a client, `remove` in a tag.
4. Capabilities. Attach, save, reload and invalidate on a chest, an entity and a stack; a Fabric container too.
5. Data packs. One test per row above, including a bad condition and an unknown ingredient type.
6. Worlds. Save, remove a mod, reopen: warning, remap. A world from real Forge opens with its blocks.
7. Enums, fluids, biome modifiers. Then the corpus, where each mod check proves something the mod does.

## Needs from other areas

- Build: our sources in the runtime jar, one in Forge's package; `runtime.rules`; access to `PoiTypes.registerStates`;
  Fabric API's implementation classes on the compile path; `by-hand` accepting a member that Fabric's mixin gives.
- Loading: post `NewRegistryEvent`, scan for object holders and capabilities, then `postRegisterEvents`, at the points in
  the timing table; open and close our window on the game thread; post `AddPackFindersEvent`; report unsupported things.
- Network: Forge's handshake syncs only registries that are not vanilla-backed, never remaps vanilla ids, and leaves
  datapack registries to Fabric. Clients without Forge need Forge's entries numbered last (as `RegistryOrder`).
- Client: one pager for creative tabs (Forge's and Fabric's both add one); fluid client extensions.

## Spikes, and what is unverified

1. Can a mixin add `remove` to Fabric's `TagFile` codec, and do both removals then work?
2. Do two `HEAD` injections in `Ingredient.fromNetwork` run in the order of their priority as assumed?
3. What does Fabric 0.92.13 do with a world whose files name entries that are gone, and with a real Forge world?
4. Does the first resource reload run Forge's load before `Minecraft.run` freezes the registries?
5. Does Fabric's injection into `RegistryDataLoader.load` (captures locals) still apply beside Forge's hooks?

Not checked: every method of `ForgeRegistry` to override; whether `class_2966` `method_17598` needs a rule; Fabric's
loot reload order; spawn placements and entity data serializers beside Fabric's; mods' registry overrides outside
`DeferredRegister`; Fabric mods that replace vanilla entries. Nothing here was built or run.
