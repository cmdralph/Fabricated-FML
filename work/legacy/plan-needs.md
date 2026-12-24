# Forge 1.20.1: what the pinned mods need, and how it is found out

Design, not code. Measured over 55 pinned jars (47 mods, 8 libraries; Sinytra's 3 left out), renamed through `names.txt`, read as
class files only. The jars are in `wf_91e47484-d3a-1/.cache/mods`, so the recipes report is wrong that none is cached.

## 1. Seam tools and api-check

Put every platform-bound name into one record, `tools/seams/Vocabulary`, chosen by `PlatformKind`. The NeoForge instance holds
today's literals unchanged. Proof for 26.x: `listing.json`, `hooks.json`, `needs.json`, `seams.json` compare byte for byte
before and after, on all four versions, and the existing seam tests pass untouched.

| Name today (where) | Forge value |
|---|---|
| `Game.PLATFORM` `net/neoforged/` | `net/minecraftforge/` |
| `Game.EXTENSION`: added interfaces ending `Extension` | No Forge type ends so. Take every platform interface **and superclass** the patches give a game class, with their supertypes (56 types; `CapabilityProvider` is a superclass) |
| `Facts.extensionDeclaring` stops at the first extension type | Look above it when that type does not declare the method |
| `Facts.API` `net/neoforged/neoforge/`; `Names.API` | `net/minecraftforge/` without `eventbus/`, `fml/`, `forgespi/`, `api/` |
| `BUS` `net/neoforged/bus/` (Facts, Feeds, PlatformsOwn, Grouping, Reach, Needs, HookTriggers) | `net/minecraftforge/eventbus/` |
| `IModBusEvent`, `ModConfigSpec` | `net/minecraftforge/fml/event/IModBusEvent`, `.../common/ForgeConfigSpec` |
| `TagKey`, `Holder`, `Screen`, `AbstractWidget`, `TagFile`, `Biome`/`Structure` getters | Game names through `names.txt`; added members keep Forge's |
| `HookTriggers.NETWORK` (registration packages) | `net/minecraftforge/network/` |
| `NeoForgeMod` attributes | `ForgeMod`: swim_speed, nametag_distance, entity_gravity, block_reach, entity_reach, step_height_addition |
| `HookSeams.EXTENSIBLE` + `enum:` trigger from JSON | `common/IExtensibleEnum`; the trigger is the member `Owner.create` |
| `DataFiles` folders | Own list: `data/loot_modifiers`, `data/forge/biome_modifier`, `data/forge/structure_modifier`, recipe and advancement `conditions`, `forge:conditions`, `forge:` ingredient types and holder sets, `data/tags#remove`, `forge:creative_mode_tab_ordering.json`, model `loader`, `transform`, `visibility`, `forge_data`. No data maps, no enum JSON |
| `OurMixins` `neoforge/mixin/`, `members/` | `forge/...` |
| `SeamsCommand` config path; client side by package prefix | Forge `platform.json`; client classes are the `x` rows of `names.txt` |
| `ModScan` reads `neoforge.mods.toml` | `META-INF/mods.toml`, after `JarRenamer.rename` |

**Triggers.** A listener or reference names an event class (generic events by class only). An override of an `IForge*` default
or a `CapabilityProvider` method is an override trigger. An added field or static is `owner.name`; so is enum `create`. A
public API class is a class trigger. Data files are `file:`. A mixin is `@class(.method)`.

**Fault to fix first (core).** `Seams.marks` reads method selectors from the annotation. For Forge mods these stay Mojang
names, as they are refmap keys (`MixinAnnotations.kept`); hooks are Intermediary. Class marks work (`Verifier` passes refmap
targets), method marks miss. `marks` must look the selector up in the class's renamed refmap. Test: key `tick` marks `method_5773`.

**Always loaded** (with whatever the existing rules already force):

| What | Why |
|---|---|
| `CapabilityProvider` superclass; gather, save, load, invalidate, revive in Entity, BlockEntity, ItemStack, Level | Added members load for any translated mod (`Entity.java.patch:8,48,56,264,277,615`) |
| `ServerLifecycleHooks` calls | Loads SERVER configs, runs biome and structure modifiers (`ServerLifecycleHooks.java:91-99`); a data-only mod needs it |
| `SidedThreadGroups` thread creation | Else `EffectiveSide` answers CLIENT on the server |
| Login and custom payload hooks | Network area names them |
| What Forge's own listeners reach | `PlatformsOwn`, automatic |

**api-check.** Drop the declaration-only Forge remap. Check mods against the built games and the renamed Forge jars. Add
`1.20.1-ours` against `forge/build/runtime/runtime.jar` and its tables, as for 26.x. **Report:** `ci/seams.py` takes the Forge
games, jars and `platform.json` and writes `docs/SEAMS-1.20.1.md`, so `main`'s page is not overwritten.

## 2. What the mods need (of 55)

| Area | Mods | Notes |
|---|---|---|
| Loader and lifecycle | 55 | 51 listen to events (242 classes); `DistExecutor` 23; IMC 9 |
| Registries | 44 | datapack registry 5, own registry 5, MissingMappings 3 |
| Screens and render events | 40 | |
| Config | 38 | |
| Network | 35 | `SimpleChannel` 32, `NetworkHooks` 22 |
| Capabilities | 28 | `ForgeCapabilities` 21, own token 17, attach 14 |
| Models / fluids | 24 / 23 | `FluidType` 18 |
| Loot and conditions / overlay | 20 / 18 | |
| Biome modifier files / structure | 14 / 3 | |
| Enum `create` | 11 | 9 enums; `EnchantmentCategory` 7 |
| Extensions: call / override | 41 / 33 | `getCapability`, `getCustomRenderer` 20 |
| Added game members: use / override | 42 / 29 | `CreativeModeTab.builder` 22, `Holder.get` 20, `Item.initializeClient` 19 |
| Mixins | 41 | 15 target Forge classes, `ForgeGui` most |

**Not generated.** The generators left out 146 member and 35 hook items; 37 are still nobody's. By mods, write these first:

| Lost behaviour (game method) | Mods |
|---|---|
| `RenderLevelStageEvent` and `renderLevel` shape (9 mods also mix into it) | 13 |
| Reach attributes in `GameRenderer.pick` and block destroy | 13 |
| `PlayerTickEvent` (`Player.tick`) | 12 |
| `BlockEvent.BreakEvent` (`destroyBlock`) | 11 |
| `ScreenEvent.Render`; brewing registry | 8 each |
| Fluid textures (`LiquidBlockRenderer`) | 6 |
| `getAttributeModifiers`; `getBurnTime` and fuel event | 5 each |
| Sleep events | 4 |
| Recipe remainders, render types, highlight, item attribute event | 3 each |
| `isBed` 2; `PlaySound` 1; destroy item 1; retyped `LootPool` pools 1, potion mixes 1 | 1-2 |
| Every other retyped field on the recipes list | 0: no reference, AT, SRG string or mixin |

## 3. First boots and proof

Server order, each adding one thing: `ai-improvements` (config, one event), `gravestone-mod` (block, block entity, SRG string
reflection), `iron-furnaces` (ticking, capabilities, network), `ageing-spawners` (mixin into the game), `global-server-config`
(mixin into Forge), `curios` (capabilities, data load), `farmers-delight` (enum, recipes, loot modifiers), then `create`.
Client order: `better-mods-button`, `gravestone-mod`, `iron-furnaces`, `spartan-shields`, then `gnetum`, `create`.
Area proof: capabilities `sophisticated-backpacks`; network `tacz`, `create`; fluids and models `create-diesel-generators`,
`create`; registries `dynamictrees`; overlay `gnetum`; biome modifiers `alexs-mobs`; language providers `kotlin-for-forge`.

Rows for `ci/corpus-checks.tsv`, `versions` 1.20.1. **Every row runs on real Forge first**; one that fails there is wrong.
`~` is the world spawn. S server, C client. `E id`: `summon id ~ ~3 ~`, then `data get entity @e[type=id,limit=1] Health`, expect
`entity data: \d`. `B id`: `setblock ~ ~5 ~ id`, then `data get block ~ ~5 ~`, expect `block data`. `Z`: summon a zombie.
`T id`: `dt settree ~ ~5 ~ id`, then `execute unless block ~ ~5 ~ air`, expect `Test passed`. The runner gains `sleep <seconds>`.

| Mod | | Told or looked at | Must be seen |
|---|---|---|---|
| kotlin-for-forge | S | start | `Kotlin For Forge Enabled!` |
| ai-improvements | S | config file | `aiimprovements-common.toml` has `=` |
| gravestone-mod | S | B gravestone:gravestone | block data |
| iron-furnaces | S | B iron_furnace; merge raw iron and coal; sleep 12; get | `iron_ingot` |
| ageing-spawners | S | `gamerule ageingSpawners` | `is currently set to` |
| global-server-config | S | config folder | `config/forge-server.toml` exists (it moved) |
| curios | S | start | `Loaded [1-9]\d* curio slots` |
| farmers-delight | S | lit stove, pot above; merge rice; sleep 3; get | `CookTime: [1-9]` |
| create | S | creative motor, shaft above; sleep 3; get shaft | `Speed: -?[1-9]` |
| create-connected | S | motor, parallel gearbox; sleep 3; get | `Speed: -?[1-9]` |
| create-diesel-generators | S | B distillation_tank | block data |
| sophisticated-backpacks | S | B backpack | `backpackData` |
| sophisticated-core | S | config folder | `sophisticatedcore-common.toml` |
| spartan-weaponry | S | Z; iron dagger in hand; sleep 1; `attribute ... attack_damage get` | value 4 or more |
| spartan-shields | S | Z; iron shield in off hand; `enchant ... spartanshields:payback` | `Applied enchantment` |
| enchanted-arsenal | S | Z; tacz gun; `enchant ... enchanted_arsenal:enflamed` | `Applied enchantment` |
| timeless-and-classics-zero | S | summon tacz:target_minecart; get | `entity data` |
| taczaddon | S | config folder | `taczaddon-common.toml` |
| alexs-mobs | S | E grizzly_bear | health |
| alexs-caves | S | E trilocaris; `locate biome alexscaves:magnetic_caves` | health; `nearest` |
| l_enders-cataclysm | S | E cataclysm:ender_guardian | health |
| legendary-monsters | S | E mossy_golem | health |
| mowzies-mobs | S | E foliaath | health |
| ice-and-fire-dragons | S | E hippogryph | health |
| goety | S | E zombie_servant | health |
| guard-villagers | S | E guard | health |
| touhou-little-maid | S | E maid | health |
| irons-spells-n-spellbooks | S | E apothecarist | health |
| caelus | S | Z; `attribute ... caelus:fall_flying get` | `Value of attribute` |
| dynamictrees | S | T dynamictrees:oak | passed |
| dynamictreesplus | S | T saguaro_cactus | passed |
| dynamic-trees-quark | S | T dtquark:ancient | passed |
| dynamic-trees-biomes-o-plenty | S | T dtbop:fir | passed (needs BOP 19) |
| the-lost-cities | S | in `lostcities:lostcity`: forceload; sleep; setblock | `Changed the block` |
| blueprint | S | start | `Chunk Generator Modification Manager has loaded` |
| quark | S | B quark:oak_chest | block data |
| zeta | S | config folder, with quark | `quark-common.toml` |
| citadel | S | config folder | `citadel` toml |
| starlight-forge | S | `time set noon`; daylight detector; sleep 2; `execute if block ...[power=15]` | `Test passed` |
| krypton-fnp | S | start | `configuration manager, loaded [1-9]` |
| radium | S | start | `Loaded configuration file for .*options available` |
| better-mods-button | C | probe `look=title` | its widget on the title screen |
| bulk-villager-trading | C | probe `look=merchant` (new): open a trade screen | its button among the widgets |
| chloride | C | start | `LOADED CHLORIDE` |
| oculus | C | config folder | `oculus.properties` has `enableShaders=` |
| rubidium-extra | C | start | `Loaded configuration file for` |
| gnetum | C | join world | `gnetum.json`, and no `Error rendering overlay` |
| connector, forgified-fabric-api, connector-extras | S | start | our report names each as not supported, with the reason |

The 8 libraries are proved through the mods that need them. Weak rows (config or load line only: ai-improvements, citadel,
oculus, taczaddon, zeta, sophisticated-core) stay `unproven` until a probe comparison with real Forge passes.

## 4. Needs beyond Modrinth (`ci/corpus-needs.tsv`)

| mod | needs | build |
|---|---|---|
| taczaddon | timeless-and-classics-zero | empty: pinned 1.2.0-hotfix2 fits its ranges |
| dynamic-trees-biomes-o-plenty | biomes-o-plenty | a 19.x build of at least 19.0.0.91 (pinned 18.0.0.592 is refused) |

Every other mandatory `mods.toml` dependency is met by the pins. `corpus.py pin` should pick up both rows as it does today.

## 5. Order

1. `Vocabulary`, 26.x outputs identical. 2. Forge test games and tests (superclass, capability, `create`, `marks`). 3. `hookseams`
for 1.20.1: no hook without a trigger, table above always. 4. `api-check` with `-ours`. 5. `seams` report. 6. Rows and runner,
green on real Forge. 7. Server boots, then client boots.

## Unverified, to try first

No game was run. Command syntax (`dt settree`, data merge NBT, slot numbers), config file names, log levels and the BOP build
number are unchecked. So are `NETWORK`'s breadth and that the `required` rule alone catches every capability call (test it).
Forge's own listeners may make so many hooks "heard" that little loads on demand: count this in step 3.
