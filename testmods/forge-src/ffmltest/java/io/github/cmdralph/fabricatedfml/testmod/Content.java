package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * What the client's checks need of both sides: an item that goes on when the held stack changes, and a creative tab of
 * the mod's own with a search bar, which holds it; and a particle.
 */
final class Content {
	/** An item whose stacks take each other's place without a swap, and without giving up a block half broken. */
	private static final class Sticky extends Item {
		private Sticky() {
			super(new Item.Properties());
		}

		@Override
		public boolean shouldCauseBlockBreakReset(ItemStack oldStack, ItemStack newStack) {
			return false;
		}

		@Override
		public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
			return false;
		}
	}

	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, FfmlTest.ID);
	private static final DeferredRegister<CreativeModeTab> TABS =
			DeferredRegister.create(Registries.CREATIVE_MODE_TAB, FfmlTest.ID);
	private static final DeferredRegister<ParticleType<?>> PARTICLES =
			DeferredRegister.create(ForgeRegistries.PARTICLE_TYPES, FfmlTest.ID);
	static final RegistryObject<SimpleParticleType> SPARK = PARTICLES.register("spark", () -> new SimpleParticleType(false));
	static final RegistryObject<Item> STICKY = ITEMS.register("sticky", Sticky::new);
	static final RegistryObject<CreativeModeTab> SEARCHED = TABS.register("searched", () -> CreativeModeTab.builder()
			.title(Component.literal("ffmltest"))
			.icon(() -> new ItemStack(STICKY.get()))
			.withSearchBar()
			.displayItems((parameters, output) -> {
				output.accept(STICKY.get());
				output.accept(FfmlTest.TOKEN.get());
			})
			.build());

	private Content() {
	}

	static void register(IEventBus modBus) {
		ITEMS.register(modBus);
		TABS.register(modBus);
		PARTICLES.register(modBus);
		ResourceKey<CreativeModeTab> key = ResourceKey.create(Registries.CREATIVE_MODE_TAB, FfmlTest.id("searched"));
		modBus.addListener(EventPriority.NORMAL, false, BuildCreativeModeTabContentsEvent.class, event -> {
			if (event.getTabKey() == key) {
				event.getEntries().putAfter(new ItemStack(STICKY.get()), new ItemStack(FfmlTest.PROBE_ITEM.get()),
						CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
			}
		});
	}
}
