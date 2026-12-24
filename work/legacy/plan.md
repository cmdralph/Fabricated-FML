# The plan for the Forge 1.20.1 backend

The area plans say what is built: [build](plan-build.md), [start-up](plan-loader.md), [registries and data](plan-registries.md),
[network](plan-network.md), [client](plan-client.md), [what mods need](plan-needs.md). A review of them found faults. **Where this page
differs, it wins.** All of it was read in sources and bytecode; no game has run yet.

## Corrections

| # | Area | What holds |
|---|---|---|
| 1 | Start-up | The calls that start Forge are our own required injections at Forge's places, not generated hooks: `ClientModLoader.begin` before the pack repository's first reload, `ForgeGui`, `initClientHooks` and `completeModLoading` in `Minecraft`, `ServerModLoader.load` in `Main`. `class_310#<init>`, its overlay lambda and the server's `Main` stay the game's (`hooks.rules`). One recipe for the whole constructor would let one Fabric mixin take away all of Forge. The launch stops only when one of these few can't be applied, and names the mod |
| 2 | Start-up | `class_2966#method_12851` (bootstrap) stays the game's: Forge's version no longer calls the method that Fabric API's trackers hang on, and no mod's block would get a state id. `NetworkHooks.init()` and the snapshot of vanilla's registries are called before mods are made |
| 3 | Client | Forge's load stage starts on a worker as soon as the first reload is made, before `Minecraft.run`, where Fabric freezes. An injection after Fabric's there opens our window and completes a future; `startModLoading` waits for it |
| 4 | Client | When a mod fails while it registers, `revertTo` clears the intrusive holders it left, or Fabric's freeze crashes the game before Forge's error screen shows |
| 5 | Registries | `VanillaForgeRegistry` gives the game's own maps as slave maps (block states, items by block, points of interest), which `GameData`'s getters return. `getDelegate` answers only with a `Holder.Reference`, else with nothing or Forge's message |
| 6 | Registries | An alias for a remapped name needs the registry opened around it, and one that is there already is skipped; another target is refused with a message. The interface is `FabricRegistry` |
| 7 | Registries | The enum create methods come with the recipes (`games` fills them). There is no enum plugin. `EnchantmentCategory` and `GrassColorModifier` also lose `abstract` |
| 8 | Registries | Forge's snapshots apply to Forge's own and mods' registries as published; for those backed by the game's, only names are compared. The split is by registry |
| 9 | Data | `PotionBrewing.Mix`: the game's constructor, which Fabric API calls, also fills Forge's fields. The same for every constructor that Forge replaced: `CreativeModeTab`, `TagAppender`, `IntrinsicTagAppender`, `ServerStatus`, `LootPool` |
| 10 | Data | Fabric API's injectors in three methods that Forge's version no longer calls: hoppers (`class_2614#method_11243` stays the game's, with the mixin of 26.x), loot conditions (`class_60#method_51194` stays the game's; ours checks Forge's conditions in `method_51195`), single-block drawing (`class_778#method_3374` for models that Fabric calls not vanilla) |
| 11 | Data | Packs of mods are served by Fabric API, as on 26.x; `begin` and the server's pack set-up don't add them again |
| 12 | Network | The negotiation at login is one required mixin of ours at the head of `tick`; the hooks around it stay the game's. A state of the login that only half of the hooks know makes every player wait 30 seconds |
| 13 | Network | One `IngredientMixin` for JSON and network, with the registries |
| 14 | EventBus | `ModLauncherFactory` is replaced; no redirect in `NetworkInstance` |
| 15 | Blocks | `getAppearance` comes from Forge and from Fabric API with the same signature: `BlockDefaultsMixin` and `BlockStateDefaultsMixin` as on 26.x |
| 16 | HUD | The selected item's name moves up with `leftHeight` and `rightHeight` |
| 17 | World guard | Belongs to the registries, which read `fml.LoadingModList` |

General rules behind them, for core and tools: a method with an injector must not lose its last caller unseen; a constructor of the
game's that stays must fill what Forge added; a class whose superclass changed must still have a constructor that works when its own
hook is left out; a difference that only the compiler made is no hook.

## Not a goal

Joining a real Forge server. Such a server is refused with a message, not joined half.

## Order

| Step | Done when |
|---|---|
| 1. The general rules above | tests; 26.x generated anew and its runs pass |
| 2. `forge/1.20.1` builds with an empty runtime | the jar is there; the checks of the build pass |
| 3. Start-up, languages, EventBus, configs | a server with no mod, then with `ai-improvements`, reaches its console |
| 4. Registries, data, capabilities | `gravestone-mod`, `iron-furnaces`, `farmers-delight` on a server |
| 5. Network | a client joins that server |
| 6. Client | `better-mods-button`, then `gravestone-mod` in a world, screenshots looked at |
| 7. Test mod for Forge | its checks pass on real Forge first, then on ours |
| 8. Corpus with checks | 40 of 50 on both sides |
