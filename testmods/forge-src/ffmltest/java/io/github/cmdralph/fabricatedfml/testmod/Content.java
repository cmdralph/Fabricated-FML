package io.github.cmdralph.fabricatedfml.testmod;

import java.util.function.Consumer;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.client.extensions.common.IClientMobEffectExtensions;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * What the client's checks need of both sides: an item that goes on when the held stack changes, and a creative tab of
 * the mod's own with a search bar, which holds it; a particle; an effect; and items that are drawn in ways of their own.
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

		@Override
		public void initializeClient(Consumer<IClientItemExtensions> consumer) {
			consumer.accept(HudListenersCheck.nameFont());
		}
	}

	/** An effect whose icon on the HUD is the mod's to draw. */
	private static final class Glum extends MobEffect {
		private Glum() {
			super(MobEffectCategory.NEUTRAL, 0x808080);
		}

		@Override
		public void initializeClient(Consumer<IClientMobEffectExtensions> consumer) {
			consumer.accept(HudListenersCheck.icon());
		}
	}

	/** An item that draws itself, and changes how the arm holds it. */
	private static final class Gadget extends Item {
		private Gadget() {
			super(new Item.Properties());
		}

		@Override
		public void initializeClient(Consumer<IClientItemExtensions> consumer) {
			consumer.accept(ItemRendererCheck.gadget());
		}
	}

	/** A helmet with a model of its own. */
	private static final class Helm extends ArmorItem {
		private Helm() {
			super(ArmorMaterials.IRON, ArmorItem.Type.HELMET, new Item.Properties());
		}

		@Override
		public void initializeClient(Consumer<IClientItemExtensions> consumer) {
			consumer.accept(ItemRendererCheck.helm());
		}
	}

	private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, FfmlTest.ID);
	private static final DeferredRegister<CreativeModeTab> TABS =
			DeferredRegister.create(Registries.CREATIVE_MODE_TAB, FfmlTest.ID);
	private static final DeferredRegister<ParticleType<?>> PARTICLES =
			DeferredRegister.create(ForgeRegistries.PARTICLE_TYPES, FfmlTest.ID);
	private static final DeferredRegister<MobEffect> EFFECTS =
			DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, FfmlTest.ID);
	static final RegistryObject<MobEffect> GLUM = EFFECTS.register("glum", Glum::new);
	static final RegistryObject<SimpleParticleType> SPARK = PARTICLES.register("spark", () -> new SimpleParticleType(false));
	static final RegistryObject<Item> STICKY = ITEMS.register("sticky", Sticky::new);
	static final RegistryObject<Item> GADGET = ITEMS.register("gadget", Gadget::new);
	static final RegistryObject<Item> HELM = ITEMS.register("helm", Helm::new);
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
		EFFECTS.register(modBus);
		ResourceKey<CreativeModeTab> key = ResourceKey.create(Registries.CREATIVE_MODE_TAB, FfmlTest.id("searched"));
		modBus.addListener(EventPriority.NORMAL, false, BuildCreativeModeTabContentsEvent.class, event -> {
			if (event.getTabKey() == key) {
				event.getEntries().putAfter(new ItemStack(STICKY.get()), new ItemStack(FfmlTest.PROBE_ITEM.get()),
						CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
			}
		});
	}
}
