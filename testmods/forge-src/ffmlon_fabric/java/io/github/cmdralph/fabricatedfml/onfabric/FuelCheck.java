package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.reflect.Method;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;

/**
 * A fuel added the way a Fabric mod adds one, by Fabric API's registry, which Forge's furnaces have to know of. Fabric API
 * is named by reflection only, as the test mods are built without it.
 */
final class FuelCheck {
	private static final ResourceLocation TINDER = ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "tinder");
	private static final int BURN_TICKS = 400;

	private FuelCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterEvent.class,
				event -> event.register(Registries.ITEM, TINDER, () -> new Item(new Item.Properties())));
		modBus.addListener(EventPriority.NORMAL, false, FMLCommonSetupEvent.class, event -> event.enqueueWork(FuelCheck::add));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStartedEvent.class, event -> started());
	}

	private static void add() {
		Item tinder = ForgeRegistries.ITEMS.getValue(TINDER);
		try {
			Class<?> registry = Class.forName("net.fabricmc.fabric.api.registry.FuelRegistry");
			// The one for an item, not the one for a tag. Its types have other names at run time than here.
			for (Method method : registry.getMethods()) {
				if (method.getName().equals("add") && method.getParameterTypes()[0].isInstance(tinder)) {
					method.invoke(registry.getField("INSTANCE").get(null), tinder, BURN_TICKS);
					return;
				}
			}
			throw new IllegalStateException("FuelRegistry takes no item");
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Fabric API's fuel registry can't be used", e);
		}
	}

	private static void started() {
		int burns = ForgeHooks.getBurnTime(new ItemStack(ForgeRegistries.ITEMS.getValue(TINDER)), RecipeType.SMELTING);
		OnFabric.report("fuel", burns == BURN_TICKS ? null : "an item added to FuelRegistry burns for " + burns);
	}
}
