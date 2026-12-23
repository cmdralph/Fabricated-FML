package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** An item that goes on breaking a block when the held stack changes, in a creative tab with a search bar of its own. */
public final class ItemProbe {
	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FfmlTest.ID);
	private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, FfmlTest.ID);

	static final DeferredItem<Item> STICKY = ITEMS.registerItem("sticky", Sticky::new);
	static final DeferredHolder<CreativeModeTab, CreativeModeTab> SEARCHED = TABS.register("searched", () -> CreativeModeTab.builder()
			.title(Component.literal("ffmltest"))
			.withSearchBar()
			.icon(() -> new ItemStack(STICKY.get()))
			.displayItems((parameters, output) -> output.accept(STICKY.get()))
			.build());

	private ItemProbe() {
	}

	public static void register(IEventBus modBus) {
		ITEMS.register(modBus);
		TABS.register(modBus);
	}

	private static final class Sticky extends Item {
		private Sticky(Item.Properties properties) {
			super(properties);
		}

		@Override
		public boolean shouldCauseBlockBreakReset(ItemStack oldStack, ItemStack newStack) {
			return false;
		}
	}
}
