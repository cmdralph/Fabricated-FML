package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.LootTableLoadEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;

/**
 * A small NeoForge mod that proves what it does in the log: one line "[ffmltest] PASS check SIDE" for each thing that
 * worked, "[ffmltest] FAIL check: why" for each that did not.
 */
@Mod(FfmlTest.ID)
public final class FfmlTest {
	public static final String ID = "ffmltest";

	private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);

	public static final DeferredBlock<ProbeBlock> PROBE = BLOCKS.registerBlock("probe", ProbeBlock::new);
	public static final DeferredItem<BlockItem> PROBE_ITEM = ITEMS.registerSimpleBlockItem(PROBE);
	/** A block with a state each for two ways to name a model of a kind of its own. */
	static final DeferredBlock<RedstoneLampBlock> MARKED = BLOCKS.registerBlock("marked", RedstoneLampBlock::new);
	public static final DeferredItem<Item> TOKEN = ITEMS.registerSimpleItem("token");
	/** A registry without its default entry, which the game must not mind in a mod's. */
	private static final ResourceKey<Registry<String>> WORDS = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath(ID, "words"));
	/** The registries in the order mods were asked to fill them. */
	static final List<ResourceKey<? extends Registry<?>>> FILLED = new ArrayList<>();

	public FfmlTest(IEventBus modBus) {
		BLOCKS.register(modBus);
		ITEMS.register(modBus);
		Builders.register(modBus);
		PayloadCheck.register(modBus);
		WorldGenCheck.register(modBus);
		ServerEventsCheck.register(modBus);
		DrownCheck.register(modBus);
		BowCheck.register(modBus);
		ItemProbe.register(modBus);
		WorldCheck.register(modBus);
		LivingCheck.register(modBus);
		PorousBlock.register(modBus);
		ParticleCheck.register(modBus);
		if (FMLEnvironment.getDist().isClient()) {
			KeyCheck.register(modBus);
			CommandCheck.register();
			TagUpdateCheck.register();
			NumbersCheck.register();
			ParticleCheck.registerClient(modBus);
			PayloadCheckClient.register(modBus);
			StandaloneCheck.register(modBus);
			ModelKindCheck.register(modBus);
			SectionCheck.register();
			TransitionCheck.register(modBus);
			HudEvents.register(modBus);
			ScreenCheck.register(modBus);
			RenderCheck.register(modBus);
			ModelCheck.register(modBus);
		}
		modBus.addListener(NewRegistryEvent.class, event -> event.create(new RegistryBuilder<>(WORDS).defaultKey(Identifier.fromNamespaceAndPath(ID, "none"))));
		modBus.addListener(RegisterEvent.class, event -> event.register(WORDS, Identifier.fromNamespaceAndPath(ID, "word"), () -> "word"));
		modBus.addListener(RegisterEvent.class, event -> FILLED.add(event.getRegistryKey()));
		modBus.addListener(BuildCreativeModeTabContentsEvent.class, FfmlTest::fillTab);
		NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, JoinCheck::joined);
		NeoForge.EVENT_BUS.addListener(LootTableLoadEvent.class, LootCheck::loading);
	}

	private static void fillTab(BuildCreativeModeTabContentsEvent event) {
		if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
			event.accept(PROBE_ITEM);
			event.accept(TOKEN);
		}
	}
}
