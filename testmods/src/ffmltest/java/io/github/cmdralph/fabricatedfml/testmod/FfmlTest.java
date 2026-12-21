package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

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
	public static final DeferredItem<Item> TOKEN = ITEMS.registerSimpleItem("token");

	public FfmlTest(IEventBus modBus) {
		BLOCKS.register(modBus);
		ITEMS.register(modBus);
		modBus.addListener(BuildCreativeModeTabContentsEvent.class, FfmlTest::fillTab);
		NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, JoinCheck::joined);
	}

	private static void fillTab(BuildCreativeModeTabContentsEvent event) {
		if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
			event.accept(PROBE_ITEM);
			event.accept(TOKEN);
		}
	}
}
