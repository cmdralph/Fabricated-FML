package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.FuelValues;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A fuel added the way a Fabric mod adds one, by Fabric API's event, which the server has to hear although NeoForge takes
 * its fuels from a data map. Fabric API is named by reflection only, as the test mods are built without it.
 */
@EventBusSubscriber(modid = OnFabric.ID)
public final class FuelCheck {
	private static final Logger LOGGER = LoggerFactory.getLogger(OnFabric.ID);
	private static final Identifier TINDER = Identifier.fromNamespaceAndPath(OnFabric.ID, "tinder");
	private static final int BURN_TICKS = 400;

	private FuelCheck() {
	}

	@SubscribeEvent
	public static void register(RegisterEvent event) {
		event.register(Registries.ITEM, TINDER, () -> new Item(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, TINDER))));
	}

	@SubscribeEvent
	public static void listen(FMLCommonSetupEvent event) throws ReflectiveOperationException {
		Class<?> events = Class.forName("net.fabricmc.fabric.api.registry.FuelValueEvents");
		Class<?> callback = Class.forName("net.fabricmc.fabric.api.registry.FuelValueEvents$BuildCallback");
		InvocationHandler adds = (proxy, method, arguments) -> {
			if (method.getDeclaringClass() == Object.class) {
				return switch (method.getName()) {
					case "equals" -> proxy == arguments[0];
					case "hashCode" -> System.identityHashCode(proxy);
					default -> "a fuel of ffmlon_fabric";
				};
			}

			((FuelValues.Builder) arguments[0]).add(BuiltInRegistries.ITEM.getValue(TINDER), BURN_TICKS);
			return null;
		};
		Object listener = Proxy.newProxyInstance(callback.getClassLoader(), new Class<?>[] {callback}, adds);
		Class.forName("net.fabricmc.fabric.api.event.Event").getMethod("register", Object.class)
				.invoke(events.getField("BUILD").get(null), listener);
	}

	@SubscribeEvent
	public static void started(ServerStartedEvent event) {
		ItemStack tinder = new ItemStack(BuiltInRegistries.ITEM.getValue(TINDER));
		int burns = tinder.getBurnTime(null, event.getServer().overworld().fuelValues());
		if (burns == BURN_TICKS) LOGGER.info("[{}] PASS fuel", OnFabric.ID);
		else LOGGER.error("[{}] FAIL fuel: an item added by FuelValueEvents burns for {}", OnFabric.ID, burns);
	}
}
