package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.EmptyFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Two fluids that say no {@code FluidType}, as those of a Fabric mod: one in the game's tag of water and one in no tag.
 * NeoForge itself throws for them, so this mod, which it can't load, is where they can be.
 */
@EventBusSubscriber(modid = OnFabric.ID)
public final class FluidCheck {
	private static final Logger LOGGER = LoggerFactory.getLogger(OnFabric.ID);
	private static final Identifier BRINE = Identifier.fromNamespaceAndPath(OnFabric.ID, "brine");
	private static final Identifier SLUDGE = Identifier.fromNamespaceAndPath(OnFabric.ID, "sludge");

	private FluidCheck() {
	}

	@SubscribeEvent
	public static void register(RegisterEvent event) {
		event.register(Registries.FLUID, BRINE, () -> new EmptyFluid() {
		});
		event.register(Registries.FLUID, SLUDGE, () -> new EmptyFluid() {
		});
	}

	@SubscribeEvent
	public static void started(ServerStartedEvent event) {
		String problem = wrong(BuiltInRegistries.FLUID.getValue(BRINE), NeoForgeMod.WATER_TYPE.value());
		if (problem == null) problem = wrong(BuiltInRegistries.FLUID.getValue(SLUDGE), NeoForgeMod.EMPTY_TYPE.value());
		if (problem == null) LOGGER.info("[{}] PASS fluid", OnFabric.ID);
		else LOGGER.error("[{}] FAIL fluid: {}", OnFabric.ID, problem);
	}

	private static String wrong(Fluid fluid, FluidType expected) {
		FluidType type = fluid.getFluidType();
		return type == expected ? null : BuiltInRegistries.FLUID.getKey(fluid) + " has the type " + type + " instead of " + expected;
	}
}
