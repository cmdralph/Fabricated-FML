# Forge 1.20.1 backend: networking

Design only. Nothing here was built or run. "Forge:" paths are under `.refs/forge-1.20.1/src/main/java/net/minecraftforge/`,
"patch:" under `.refs/forge-1.20.1/patches/minecraft/net/minecraft/`. `F/` is
`forge/src/runtime/java/io/github/cmdralph/fabricatedfml/forge/`.

## The shape
1. Forge's network classes are used as published, renamed: `SimpleChannel`, `EventNetworkChannel`, `NetworkRegistry`,
   `NetworkInstance`, `HandshakeHandler`, `LoginWrapper`, `NetworkHooks`, `PlayMessages`, `ConfigSync`, `ServerStatusPing`,
   the filters. The wire format stays Forge's.
2. One redirect: `NetworkInstance` builds its event bus with `useModLauncher` (runtime.rules, as for NeoForge).
3. Forge's changes to game classes come from generated hooks and members. No hand-written copy of them.
4. A few mixins of ours settle the places where Fabric API 0.92.13 and Forge meet.

1.20.1 has no configuration phase and no typed payloads. So NeoForge's `Negotiation`, `FabricPayloads`, `PlayBuffers`,
`SlotDisplayMixin`, `ItemAttributeModifiersMixin` and the configuration mixins have nothing to follow them.
`OtherClients`, `RegistryOrder` and the registry sync and filter mixins do carry over.

## Game changes the hooks must give
| Game class (Intermediary) | Forge's change | Patch |
|---|---|---|
| class_2899, 2913, 2658, 2817 (custom query and payload) | implement `ICustomPacket`: interface and its three methods | seen with javap in Forge's patched jar |
| `ClientIntentionPacket` | field `fmlVersion`, default set, `\0FML3\0` written and read | patch: ClientIntentionPacket |
| `Connection` | `activationHandler` set on connect, run in `channelActive` | patch: Connection |
| login listener (server) | new `NEGOTIATING` branch calls `tickNegotiation`; replies go to `onCustomPayload` | patch: ServerLoginPacketListenerImpl |
| login listener (client) | Forge queries handled first; `handleClientLoginSuccess`; mismatch screen | patch: ClientHandshakePacketListenerImpl |
| handshake listeners | `ServerLifecycleHooks.handleServerLogin` | patch: Server(Memory)HandshakePacketListenerImpl |
| play listeners, `PlayerList` | `onCustomPayload`; `sendMCRegistryPackets` | patch: ServerGamePacketListenerImpl, ClientPacketListener, PlayerList |
| `EntityDataSerializers` | mod serializers, ids from 256 | patch: EntityDataSerializers |
| `ServerStatus`, `ServerData`, pinger, list | `forgeData` | see below |

`ServerStatus` is a record that gains a component (patched class_2926 has a 6-argument constructor). Keep the game's
5-argument constructor too. If the generator cannot add the component without breaking Fabric mods, leave the Forge mark out
of the server list. Joining does not depend on it.

## Where Fabric API and Forge meet
Hooks are applied before Mixin (decision 0008), so Fabric's `HEAD` injections run before Forge's inserted code.

| Meeting point | What happens | Answer |
|---|---|---|
| Recipe ingredients | Both write marker `-1` plus an id. Fabric's `IngredientMixin` reads first and **throws** for an id it does not know (bytecode of `injectFromPacket`). Every Forge custom ingredient breaks recipe sync over TCP. | `IngredientMixin` of ours at `HEAD` of `method_8086`, before Fabric's: unknown to Fabric and marker `-1` means `CraftingHelper.getIngredient`; else rewind |
| `minecraft:register` / `unregister` | Fabric consumes and cancels. Forge's `MCRegisterPacketHandler` never hears; no `ChannelRegistrationChangeEvent`. | `HEAD` mixin (priority 500) on both play listeners, for these two ids only: call `NetworkHooks.onCustomPayload`, reset the reader index (`method_36170` returns the buffer itself), do not cancel |
| Login query replies | Fabric's `HEAD` sees Forge's replies, logs "Query ID not found", returns false; Forge still gets them. Log noise only. | If seen in game: `HEAD` mixin that handles them and cancels while Forge's negotiation is not done (flag set around `tickNegotiation`) |
| Login order | Forge negotiates in `NEGOTIATING`. Fabric queries at `READY_TO_ACCEPT` (its redirect of `acceptPlayer`). One after the other; both count ids from 0 but never overlap. | Nothing |
| Play payloads | Fabric takes only channels it has handlers for and reads nothing otherwise. | Nothing |
| Menus | `NetworkHooks.openScreen` sends `fml:play`; Fabric's screen handler API has its own channel. | Nothing |

Ingredient writing needs one promise from hooks: never copy Forge's `final` onto `Ingredient.toNetwork`. Fabric's
`CustomIngredientImpl` overrides `method_8088` and would not load.

## Registry and config sync
Split by owner, so nothing is synced twice.
- Registries backed by the game's: Fabric API syncs them, in play, on join, and skips the host.
- Forge-only and mod-made registries (`entity_data_serializers`, `fluid_types`, mods' own): Forge's login snapshot.
  `getRegistryNamesForSyncToClient` and the snapshot must list only these.
- `potion` and `recipe_serializer` are synced by Forge (GameData.java) and not by Fabric. The wire names them mostly, not
  numbers. The registries area decides whether to mark them for Fabric.
- Server configs: Forge's `ConfigSync`, unchanged. Client on a server without Forge loads the defaults
  (`NetworkHooks.handleClientLoginSuccess`).
- Tier sorting: `TierSortingRegistry` as published; lifecycle calls `init`. It is not sent on memory connections.

## The cases
| Case | Behaviour |
|---|---|
| Both with this mod, same mods | Forge's handshake, then Fabric's, then Fabric registry sync. |
| Plain Fabric client, mods allow it | It sends no FML marker, so Forge treats it as vanilla and sends no queries. It keeps all Fabric content; Forge's extras are filtered. |
| Plain Fabric client, mods do not allow it | `handleServerLogin` refuses with Forge's own "require Forge on the client" text (channel without `ACCEPTVANILLA`, or a synced datapack registry). With mod content only, Fabric's registry sync refuses and names what is missing. |
| Vanilla client | Same rules as real Forge. |
| Client with these mods, plain or vanilla server | Joins; default server configs; no Forge refusal. |
| Single player | Handshake runs on the memory connection without snapshots or config apply. The hook on `ClientIntentionPacket`'s constructor must set `fmlVersion`, since nothing is serialized. |
| LAN | Guests are normal TCP. `allowLogins` needs `handleServerStarted` on the integrated server. |
| Client with this mod but no Forge mods | Counted as vanilla if the runtime library is not loaded (to confirm with loader). Stricter than real Forge; accepted. |
| Real Forge server | **Not a goal.** The brief's goal is running Forge mods on a Fabric install, client or server. |

Real Forge server: its mod list names the game's own registries (`minecraft:block`), ours never does. `ForeignServerMixin`
sees that in `handleServerModListOnClient` and disconnects with "not supported". Nothing is half-synced.

## Clients without Forge
Forge's filter (`VanillaConnectionNetworkFilter`) drops everything not from `minecraft`. That would harm Fabric mods.

| What | Rule |
|---|---|
| Attributes (not synced by anyone on 1.20.1) | drop those registered by Forge or a Forge mod |
| Tags | drop registries Forge or its mods made, and Forge's entries elsewhere |
| Command tree | cleaned where it is made (`CommandTreeMixin`), `forge` argument types only |
| Fabric's registry map | drop `forge` entries only (`forge:enum`, `forge:modid` argument types would refuse every plain client). Mods' entries stay, so Fabric refuses as usual |

`RegistryOrder` numbers Forge's entries last before the registries close. Recipes with Forge custom ingredients or mod
serializers fail on a vanilla or plain client on real Forge too; we do not change that.

## What the 50 pinned mods (and 8 dependencies) do
Counted from class constant pools, nested jars included. Lower bounds: names built at run time are not seen.

| Use | Mods | Use | Mods |
|---|---|---|---|
| `SimpleChannel` | 28 (+4 deps) | own login messages | 3 |
| `PacketDistributor` | 15 (+4) | custom ingredient serializer | 5 |
| `openScreen` / `getEntitySpawningPacket` | 17 / 17 | `TierSortingRegistry.registerTier` | 3 |
| `IEntityAdditionalSpawnData` | 12 | mixin into `ClientPacketListener` | 5 (+1) |
| server config | 13 | mixin into `Connection`, a login or server play listener | 1 to 3 each |
| `acceptMissingOr` / `ACCEPTVANILLA` / `ABSENT` | 1 | `ChannelRegistrationChangeEvent`, `isRemotePresent` | 0 |

So menus, spawn data and configs are the main checks. Most modded servers will refuse plain clients, as on real Forge
(a mod's own version predicate could still accept them). Connector mixes into Forge's handshake and filters; it is an
incompatibility question for the needs area, not this one.

## Files
| File | Follows | Lines |
|---|---|---|
| `F/network/OtherClients.java` | neoforge `OtherClients` | 110 |
| `F/network/RegistryOrder.java` | neoforge `RegistryOrder` | 50 |
| `F/mixin/network/RegistrySyncMixin.java` (targets private `sendPacket(ServerPlayer, handler)`) | `RegistrySyncMixin` | 35 |
| `F/mixin/network/VanillaFilterMixin.java`, `CommandTreeMixin.java` | same names | 40, 35 |
| `F/mixin/network/TagPayloadAccess.java`, `TagsPacketAccess.java`, `MappedRegistryAccess.java` | same names | 15 each |
| `F/mixin/network/IngredientMixin.java` | Forge's Ingredient patch | 35 |
| `F/mixin/network/ServerRegisterChannelsMixin.java`, `client/ClientRegisterChannelsMixin.java` | neoforge `ServerPayloadMixin` | 30 each |
| `F/mixin/network/LoginQueryMixin.java` (only if step 3 shows the warning) | none | 40 |
| `F/mixin/network/client/ForeignServerMixin.java` | none | 30 |
| `forge/src/runtime/resources/fabricated-fml.network.mixins.json` (Java 17) | neoforge's | 25 |
| Unit tests: order, filters, ingredient marker peek | neoforge's tests | 150 |

## Runs and checks
| Run (1.20.1) | Like | Proves |
|---|---|---|
| `host-testmod` / `joined` | same | channel round trip, `isRemotePresent`, login message, server config value, menu data, spawn data, tier sync, `forge:split` of a large recipe set, custom ingredient in a recipe, registration event |
| `host-plain` / `joined-plain` | same | Fabric client on a server whose Forge test mod allows it; Fabric content still there |
| `host-vanilla` / `joined-vanilla` | same | client without Fabric API joins |
| `host-content` / `refused-plain` | same | refused with missing entries named; no `forge:` among them |
| `host-testmod` / `refused-forge` | new | refused with "require Forge" |
| `host-fabric` / `joined-on-fabric` | new | client with Forge mods joins a plain Fabric server, default configs |
| testmod client run (single player) | existing | handshake on the memory connection |

The `large` check of 26.x sends one 10 MB payload. 1.20.1 cannot (the game caps payloads), so it splits a vanilla packet.
LAN is checked by hand once: open to LAN, join with a second client.

## Order
| Step | Done when |
|---|---|
| 1. Hooks and members for the table above; redirect | checks of hooks pass; a dedicated server and client start |
| 2. Handshake and channels, with register-channel mixins and `IngredientMixin` | `host-testmod` / `joined` channel, login, ingredient, event pass; each fails without its mixin |
| 3. Read the logs for login warnings; `LoginQueryMixin` if there | no "Query ID" line in `joined` |
| 4. Menu, spawn, config, tier, split | those checks pass |
| 5. `OtherClients`, order, filters | plain, vanilla and both refused runs pass |
| 6. Status ping, `ForeignServerMixin`, single player, LAN | server list shows the mark or the limit is listed; hand check noted |

## Open and unverified
- Mixin order at `HEAD` (priority 500 runs before Fabric's) is assumed. Step 2's tests show it.
- Netty and authenticator threads must be in Forge's sided thread groups. Without it, every Forge payload disconnects
  ("Illegal packet received", `NetworkHooks.validateSideForProcessing`).
- A client missing a filtered `forge` entry that is not last (an older saved world): does Fabric 0.92.13 accept the gap?
- The brief said the Fabric API 1.20.1 jar is in the Gradle cache; it was read from the main checkout's `.cache/mods`.
