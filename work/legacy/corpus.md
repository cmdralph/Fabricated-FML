# The legacy corpus (Forge 47, Minecraft 1.20.1)

Paths: WT = this repository, FORGE = .refs/forge-1.20.1 (ff5a886),
JARS = .claude/worktrees/wf_91e47484-d3a-1/.cache/mods. Counting scripts: scratchpad/legacy/corpus-work/. Nothing was run;
everything below is read from jar bytes and source.

## 1. The pinned list
- Yes: WT/ci/corpus/1.20.1.json, committed 8576302c (2026-12-22). 50 mods and 8 dependencies, none missing.
- Made by `ci/corpus.py pin` (pick(), resolve()): Modrinth search for loader forge and 1.20.1 by downloads (438 hits looked
  at of 26473), leaving out every project with a Fabric or Quilt build for 1.20.1, plus required dependencies.
- All 58 jars are in JARS and match the pinned size and SHA-512 (610 MB, 46,860 classes with nested jars).
- corpus_run.py runs `mods` only (main(), `["mods"]`), so the exit bar is over 50: 80% is 40.
- Six dependencies are marked `fabric: true` (they have Fabric builds): geckolib, terrablender, biomes-o-plenty, embeddium,
  patchouli, playeranimator. Kickoff point 10 makes the Fabric build win when both are installed.
- corpus-needs.tsv and corpus-checks.tsv have no row for 1.20.1. No ci/corpus/results or probe files for it.
- One declared incompatible pair: chloride and rubidium-extra.

## 2. Two mods that real Forge would refuse with this pin (FORGE fmlloader ModSorter.java:203-257)
- taczaddon needs mod `tacz` (mandatory); Modrinth lists no dependency. Needs a corpus-needs.tsv row for
  timeless-and-classics-zero.
- dynamic-trees-biomes-o-plenty needs biomesoplenty [19.0.0.91,); the pin has 18.0.0.592. Unverified whether any 1.20.1
  build of BOP satisfies it.

## 3. What the jars hold (58 jars)
Language loaders (META-INF/mods.toml, nested included):
- javafml: 57 of the 58 (nested jars counted). All 56 top-level mods.toml say javafml; kotlin-for-forge and connector have none
  at the top.
- kotlinforforge: only KFF's own nested kffmod. No other corpus mod is a Kotlin mod.
- lowcodefml: nested in forgified-fabric-api only.

Services (META-INF/services):
- ITransformationService: connector (and its fabric-mixin.jar). ILaunchPluginService: connector's fabric-mixin.jar.
- IModLocator, IDependencyLocator: connector. IModLanguageProvider: kotlin-for-forge, forgified-fabric-api.
- No other mod has a locator, transformation service or launch plugin.

Coremods (META-INF/coremods.json), 3 jars, 15 scripts:
- forgified-fabric-api (6): DataProvider.m_236069_ (two scripts), WeatheringCopper.m_154909_, IForgeItem (7 methods),
  IForgeBlock and IForgeBlockState.getAppearance. They call Fabric API classes.
- connector (5): CreativeModeTab (adds a constructor), LivingEntity m_6672_ and m_147215_, BaseSpawner.m_151311_,
  KeyMapping (adds a field), and the Mixin plugin classes it bundles (`injectFabricASM`).
- connector-extras (4): Container.m_271806_, VehicleInventory.m_219954_, MouseHandler.m_91526_, GeckoLib RenderProvider.of.
- Kickoff point 13: coremods affect 3 of 50 mods, all Fabric-on-Forge bridges. 0 of the other 47, 0 of the 8 dependencies.
  None of these three is a mod a Fabric player would install.
- Mixin plugins that rewrite classes with ASM: zeta (InterfaceDelegateMixinPlugin), create-connected (reads annotations),
  connector. These run inside Mixin. starlight adds its configs from a MixinConnector (`Mixins.addConfiguration`).

Forge's own class processors, which mods depend on and we would have to do (FORGE):
- Coremods (src/main/resources/coremods): field_to_method.js turns 10 field reads into method calls in Biome, Structure,
  MobEffectInstance, LiquidBlock, BucketItem, StairBlock, FlowerPotBlock, ItemStack; method_redirector.js redirects
  finalizeSpawn in 22 listed classes; field_to_instanceof.json is empty.
- Launch plugins: RuntimeDistCleaner (@OnlyIn), RuntimeEnumExtender, CapabilityTokenSubclass, ObjectHolderDefinalize, and
  eventbus's Event subclass transformer. In the corpus: @OnlyIn 36 mods (1,898 annotations), own Event subclasses 23 mods
  (266 classes), CapabilityToken subclasses 17, enum extension 11, @ObjectHolder 0.

Mixins:
- 44 mods list configs, 43 have mixin classes, 1,531 classes, 598 distinct Minecraft targets. 43 use refmaps (SRG).
  7 also write SRG names straight into annotations: chloride, forgified-fabric-api, gnetum, goety, irons-spells, oculus, radium.
- Injectors: Inject 1451, Redirect 210, ModifyExpressionValue 69, ModifyVariable 64, WrapOperation 63, ModifyArg 42,
  ModifyReturnValue 35, others 29. Config plugins 23 mods. @Overwrite in 7 (radium 101, starlight 21).
- Targets: Minecraft classes Forge patches, 42 mods. Forge classes, 17 (ForgeGui and its debug overlay: oculus, connector,
  quark, chloride, rubidium-extra, gnetum). Other mods' classes, 14.
- Injections into methods only patched Minecraft has: 13 mods, 39 methods. At-targets naming Forge or added members: 11 mods.
- Injections into methods whose body differs in Forge: 37 mods, 363 methods. Upper bound: recompilation alone can differ.
- citadel.mixins.json and lionfishapi.mixins.json are listed in the manifests of mods that depend on the jar holding them
  (alexs-mobs, alexs-caves, cataclysm).
- MixinExtras: 16 mods refer to it; 15 jarjar entries, versions 0.3.2 to 0.5.5.
- Most targeted: LivingEntity 16, Entity 14, Minecraft 13, LevelRenderer 12, Player 11, HumanoidArmorLayer 10, GameRenderer 9.

Access transformers: 41 jars' trees, 1,500 lines (776 field, 557 method, 149 class, 18 wildcard; 201 use -f). All but one
line targets Minecraft, none Forge. None uses the toml `accessTransformers` key, which Forge 47 does support (ModFile.java:128).
- Forge's own AT has 457 lines. Code outside mixins reaches 540 vanilla members that plain 1.20.1 hides (43 mods).
  36 mods rely on Forge's AT for some of them (364 mod-member pairs). Applying Forge's AT is required.

Capabilities: any use 30 mods; own capability (CapabilityToken) 17; RegisterCapabilitiesEvent 12; AttachCapabilitiesEvent 16;
ForgeCapabilities 23.
Networking: SimpleChannel 32 mods (ChannelBuilder 20, newSimpleChannel 13); EventNetworkChannel 0; NetworkHooks.openScreen
17; getEntitySpawningPacket 17; IEntityAdditionalSpawnData 12; login handshake classes 3 (tacz, connector, zeta).
Registries: DeferredRegister 36; own registries 7; DataPackRegistryEvent 6.
Sides: Modrinth: server unsupported 7 (oculus, chloride, better-mods-button, rubidium-extra, gnetum, bulk-villager-trading,
embeddium), client unsupported 4 (radium, the-lost-cities, ai-improvements, global-server-config). Jar marks: only gnetum has
clientSideOnly=true (ModDiscoverer.java:96-105 skips it on a server). displayTest: 4 mods. EventBusSubscriber limited to CLIENT:
35 mods. DistExecutor 23, FMLEnvironment 20.
Bundled jars: 20 mods have jarjar metadata. connector and krypton-fnp also carry nested jars it does not list.
Fabric builds in the same jar: none (no fabric.mod.json anywhere, nested included).
Reflection: ObfuscationReflectionHelper 14 mods; string constants like m_123_ or f_123_ in 11 (blueprint 13, taczaddon 7,
radium 5). These need SRG to Intermediary at translate time or at run time.
Loader internals: cpw.mods.* 8 mods; fml.loading (LoadingModList, moddiscovery, FMLLoader) 19.

## 4. Forge and FML classes referenced, top 60 (number of jars of 58). 760 distinct.
Shorthand in sections 4 to 6: ~ = net/minecraftforge/, Spec = common/ForgeConfigSpec, cap/ = common/capabilities/,
common/IClient... = client/extensions/common/; package prefixes of some well-known classes are left out.
~fml/common/Mod 58; ~eventbus/api/IEventBus 51; ~api/distmarker/Dist 48; ~common/MinecraftForge 48;
~eventbus/api/SubscribeEvent 48; ~fml/ModLoadingContext 46; FMLJavaModLoadingContext 46;
~fml/common/Mod$EventBusSubscriber 45; ~registries/ForgeRegistries 44; ~registries/IForgeRegistry 43;
~fml/common/Mod$EventBusSubscriber$Bus 42; ~registries/RegistryObject 41; FMLClientSetupEvent 40; Spec 39;
FMLCommonSetupEvent 39; ~fml/config/IConfigSpec 37; ~fml/config/ModConfig 37; ~fml/config/ModConfig$Type 37;
~api/distmarker/OnlyIn 36; Spec$Builder 36; ~eventbus/api/Event 36; ~registries/DeferredRegister 36; ~fml/ModList 35;
Spec$BooleanValue 34; ~network/NetworkEvent 34; ~network/NetworkEvent$Context 34; ~eventbus/api/EventPriority 33;
~network/NetworkRegistry 32; ~network/simple/SimpleChannel 32; cap/Capability 30; ~common/util/LazyOptional 30;
~event/TickEvent 29; ~fml/loading/FMLPaths 29; ~network/simple/IndexedMessageCodec 27;
~network/simple/IndexedMessageCodec$MessageHandler 27; ~registries/ForgeRegistries$Keys 27; Spec$IntValue 26;
~common/util/NonNullSupplier 26; ~network/NetworkDirection 26; ~event/TickEvent$Phase 25; ~fml/event/config/ModConfigEvent 25;
~client/event/EntityRenderersEvent 24; Spec$ConfigValue 24; ~forgespi/language/IModInfo 24; common/IClientItemExtensions 23;
cap/ForgeCapabilities 23; ~data/event/GatherDataEvent 23; ~event/entity/player/PlayerEvent 23; ~fml/DistExecutor 23;
~network/NetworkHooks 23; ~event/ForgeEventFactory 22; ~event/TickEvent$ClientTickEvent 22;
~event/entity/player/PlayerInteractEvent 22; ~fml/ModContainer 22; ~common/ForgeHooks 21; ~common/Tags 21;
~fluids/FluidType 21; ~items/IItemHandler 21; ~client/model/data/ModelData 20; ~common/ToolAction 20

## 5. Forge and FML members (declared in Forge), top 60 by number of jars. 2,280 distinct.
~common/MinecraftForge.EVENT_BUS 47; ~fml/ModLoadingContext.get 46; FMLJavaModLoadingContext.getModEventBus 46;
FMLJavaModLoadingContext.get 44; ~eventbus/api/IEventBus.addListener 43; Spec$ConfigValue.get 37;
~registries/RegistryObject.get 37; Spec$Builder.<init> 36; ~fml/ModLoadingContext.registerConfig 36;
~registries/DeferredRegister.register 36; Spec$Builder.comment 35; ~fml/ModList.get 35;
~registries/DeferredRegister.create 35; Spec$Builder.define 33; ~eventbus/api/IEventBus.post 33; Spec$Builder.push 32;
~eventbus/api/IEventBus.register 32; ~network/NetworkEvent$Context.enqueueWork 32; ~registries/ForgeRegistries.ITEMS 32;
Spec$Builder.pop 31; ~fml/config/ModConfig$Type.COMMON 31; ParallelDispatchEvent.enqueueWork 31;
~registries/ForgeRegistries.BLOCKS 31; ~registries/IForgeRegistry.getKey 31; ~eventbus/api/Event.setCanceled 29;
~fml/ModList.isLoaded 29; ~fml/loading/FMLPaths.get 29; ~network/NetworkEvent$Context.setPacketHandled 28;
Spec$Builder.defineInRange 27; ~event/entity/player/PlayerEvent.getEntity 27; ~fml/loading/FMLPaths.CONFIGDIR 27;
~network/simple/SimpleChannel.registerMessage 27; ~network/NetworkEvent$Context.getSender 26;
~registries/IForgeRegistry.getValue 26; ~common/util/LazyOptional.of 25; ~event/TickEvent.phase 25;
~network/simple/SimpleChannel.sendToServer 25; ~common/util/LazyOptional.cast 24; ~registries/ForgeRegistries.ENTITY_TYPES 24;
~network/NetworkDirection.PLAY_TO_CLIENT 23; ~event/entity/living/LivingEvent.getEntity 22; ~api/distmarker/Dist.CLIENT 21;
cap/ICapabilityProvider.getCapability 21; ~eventbus/api/Event.<init> 21; ~fml/config/ModConfig$Type.CLIENT 21;
cap/CapabilityProvider.getCapability 20; cap/ForgeCapabilities.ITEM_HANDLER 20; ~fml/ModContainer.getModInfo 20;
~fml/ModList.getModContainerById 20; ~fml/event/config/ModConfigEvent.getConfig 20; ~forgespi/language/IModInfo.getVersion 20;
~network/ChannelBuilder.clientAcceptedVersions 20; ~network/ChannelBuilder.named 20;
~network/ChannelBuilder.networkProtocolVersion 20; ~network/ChannelBuilder.serverAcceptedVersions 20;
~network/ChannelBuilder.simpleChannel 20; ~registries/ForgeRegistries.BLOCK_ENTITY_TYPES 20; Spec$Builder.build 19;
~data/event/GatherDataEvent.getGenerator 19; ~event/entity/EntityEvent.getEntity 19

## 6. Members Forge patches into the game
Method: each member reference was resolved through mod, patched-game and Forge classes. "Patched" means declared in a patched
Minecraft class where the vanilla SRG class lacks that name and descriptor, or declared in Forge and reached through a game
class (IForgeBlock, CapabilityProvider and so on). Overrides are mod methods matching such a member. equals, hashCode and
toString are left out. Only the client's patched jar was compared.
- The game diff: 756 methods, 263 fields and 82 interfaces added; 7 superclass changes (Entity, ItemStack, Level,
  BlockEntity now extend CapabilityProvider; EnderDragonPart extends PartEntity; 2 anonymous classes).
- 437 patched members are called, 195 overridden, 503 either. 50 of 58 jars use at least one (not: ai-improvements,
  bulk-villager-trading, global-server-config, kotlin-for-forge, krypton-fnp, playeranimator, rubidium-extra, terrablender).
- Used by at least 2 jars: 328; at least 5: 120; at least 10: 34; at least 20: 5.
- No SRG-named reference in any jar failed to resolve.

Called, top 45 (jars):
core/Holder.get 22; world/item/CreativeModeTab.builder 22; cap/CapabilityProvider.getCapability 20;
cap/ICapabilityProvider.getCapability 20; client/renderer/item/ItemProperties.register 19;
data/DataGenerator.getPackOutput 19; data/DataGenerator.addProvider 18; tags/ItemTags.create 15;
client/gui/screens/Screen.getMinecraft 13; client/renderer/ItemBlockRenderTypes.setRenderLayer 13; tags/BlockTags.create 13;
world/entity/EntityType$Builder.setShouldReceiveVelocityUpdates 13; world/level/material/Fluid.getFluidType 12;
IForgeBakedModel.getRenderTypes 12; IForgeItemStack.getEnchantmentLevel 12; IForgeBlockState.getSoundType 11;
client/KeyMapping.getKey 10; client/Minecraft.getPartialTick 10; world/entity/Entity.getPersistentData 10;
world/entity/EntityType$Builder.setCustomClientFactory 10; world/entity/EntityType$Builder.setUpdateInterval 10;
world/item/CreativeModeTab$Builder.withTabsBefore 10; world/item/RecordItem.<init> 10; IForgeBakedModel.getQuads 10;
IForgeBlock.getSoundType 10; IForgeEntity.shouldRiderSit 10; IForgeItemStack.canPerformAction 10;
IForgeItemStack.getCraftingRemainingItem 10; client/KeyMapping.<init> 9; client/gui/GuiGraphics.drawString 9;
client/renderer/ShaderInstance.<init> 9; world/entity/EntityType$Builder.setTrackingRange 9; IForgeItemStack.serializeNBT 9;
client/Minecraft.getItemColors 8; AbstractContainerScreen.getGuiLeft 8; AbstractContainerScreen.getGuiTop 8;
commands/synchronization/ArgumentTypeInfos.registerByClass 8; data/tags/ItemTagsProvider.<init> 8;
world/level/block/StairBlock.<init> 8; IForgeBlockState.getLightEmission 8; IForgeItem.canApplyAtEnchantingTable 8;
IForgeItem.canPerformAction 8; IForgeItem.getFoodProperties 8; IForgeItemStack.canEquip 8;
IForgeItemStack.hasCraftingRemainingItem 8

Overridden, top 36:
world/item/Item.initializeClient 20; cap/ICapabilityProvider.getCapability 14; IForgeBlock.getPistonPushReaction 13;
IForgeBlockEntity.getRenderBoundingBox 13; IForgeBlockEntity.onDataPacket 13; IForgeItem.canApplyAtEnchantingTable 13;
IForgeBakedModel.getQuads 10; IForgeBlock.getCloneItemStack 9; IForgeBlock.getSoundType 8; IForgeItem.getArmorTexture 8;
IForgeItem.shouldCauseReequipAnimation 8; IForgeBakedModel.getRenderTypes 7; IForgeBlock.onDestroyedByPlayer 7;
IForgeBlockEntity.handleUpdateTag 7; IForgeEntity.shouldRiderSit 7; IForgeBakedModel.applyTransform 6;
cap/ICapabilityProviderImpl.invalidateCaps 6; IForgeBlock.getLightEmission 6; IForgeItem.canPerformAction 6;
IForgeItem.getMaxDamage 6; IForgeItem.initCapabilities 6; IForgeItem.onEntityItemUpdate 6;
data/loot/BlockLootSubProvider.getKnownBlocks 5; world/entity/Entity.onAddedToWorld 5;
world/entity/Entity.onRemovedFromWorld 5; world/level/levelgen/structure/templatesystem/StructureProcessor.process 5;
IForgeBakedModel.getModelData 5; IForgeBlock.getExplosionResistance 5; IForgeEntity.canRiderInteract 5;
IForgeEntity.getParts 5; IForgeEntity.isMultipartEntity 5; IForgeEntity.isPushedByFluid 5; IForgeItem.getAttributeModifiers 5;
IForgeItem.getBurnTime 5; IForgeItem.getMaxStackSize 5; client/particle/Particle.shouldCull 4

## 7. The mods that look hardest
In brackets: patched members used / of them overridden / mixin classes.
- create (251/83/88): Ponder, Flywheel and Registrate nested; its own rendering engine.
- goety (206/55/47), irons-spells (96/32/33), alexs-caves (121/32/52), alexs-mobs (99/37/0; citadel has 16 mixins),
  touhou-little-maid (95/22/23), ice-and-fire (83/27/2), dynamictrees (79/30/0): the widest use of the Forge patches.
- radium (2/0/220): a Lithium port. 253 injectors, 101 overwrites, 52 target methods whose body Forge changes. It overlaps
  Fabric's Lithium.
- oculus (3/0/176) and embeddium, with chloride and rubidium-extra: renderer replacements (Iris and Sodium ports). 33 of
  oculus's mixin targets are other mods' classes.
- connector, connector-extras, forgified-fabric-api: ModLauncher services, own Mixin fork, coremods. My recommendation is to
  disable them with a reason ("this runs Fabric mods on Forge; use the Fabric versions").
- timeless-and-classics-zero (56/12/25): 4,082 classes, bundles Lua and BCEL, MixinExtras, uses the login handshake.
- kotlin-for-forge: needs its language provider. Its kfflib vector utilities call Mojang names (Vec3.add, Vec2.x, Mth.floor,
  ProfilerFiller.push) that production Forge does not have either. A link check must not mark the mod broken for them.

## 8. What the checks need for 1.20.1
corpus-checks.tsv: no row covers 1.20.1, so a mod without probe content would come out "unchecked".
Hand checks are likely for those of the 50 with no DeferredRegister or RegisterEvent: oculus, chloride, starlight-forge,
ai-improvements, better-mods-button, rubidium-extra, ageing-spawners, global-server-config, radium, gnetum,
bulk-villager-trading, krypton-fnp; also kotlin-for-forge (its kffmod logs "Kotlin For Forge Enabled!"). quark registers
through zeta; whether the probe sees its content is unverified.

The probe (testmods/src/ffmlprobe, about 1,570 lines) is NeoForge 26.x code. A 1.20.1 version needs:
- A Forge build that writes SRG names (testmods/settings.gradle includes NeoForge versions only). The plugin to use is
  unverified.
- META-INF/mods.toml with `mandatory=true`, and the AT in SRG names.
- A @Mod constructor taking FMLJavaModLoadingContext or nothing (FMLModContainer.java:73-77), not ModContainer. @Mod has no
  `dist` (javafmllanguage Mod.java:36 has only value), so the client part needs DistExecutor or FMLEnvironment.
- MinecraftForge.EVENT_BUS; TickEvent phases in place of Tick.Post; ResourceLocation for Identifier.
- ForgeConfigSpec and ConfigTracker for configs. No data maps and no data components (stacks carry NBT).
- Capabilities through getCapability and LazyOptional on block entity, entity and stack, not block capability lookups.
- FriendlyByteBuf for stacks, CompoundTag saves, recipes without RecipeHolder, loot tables from LootDataManager.
- Client: block models, item models, particle providers (Forge keys them by ResourceLocation, ParticleEngine.java.patch)
  and GUI overlay events have other APIs.
- Findings.wanted() must exclude `forge` where it excludes `neoforge`. FabricTags' pack name for Fabric API 0.92 is unverified.

The runner:
- corpus_run.py: OURS points at neoforge/{mc}; namespaces() and speak() read META-INF/neoforge.mods.toml; NO_WARNINGS
  writes neoforge-client.toml (Forge has showLoadWarnings, ForgeConfig.java:113-146; its file name is unverified);
  keep_awake() writes a server property that 1.20.1 does not have.
- smoke.build_command() knows the neoforge/ pattern only.
- game.py: client_command() adds the vanilla jar to the class path of any profile without "neoforge" in its id; whether
  Forge 47 boots that way is unverified. Only a Forge client install was found in the cache. harness/1.20.1 exists.
- Real Forge has to be run on the corpus first, as was done for NeoForge, to record ci/corpus/probe/1.20.1/.

## 9. Not checked
- Nothing was launched. Dedicated-server patches were not diffed.
- Counts are of references in bytecode, not of code that runs. Optional integrations count like any other code.
- Reflection by string was not resolved, beyond the SRG-name constants.
- "Body differs" compares normalized instructions of Forge's recompiled classes, so it overstates real source changes.
- @Shadow and @Accessor targets and refmap completeness were not verified one by one.
- 9 mods have injector targets that resolve in no class (optional or other-loader names); not examined one by one.
