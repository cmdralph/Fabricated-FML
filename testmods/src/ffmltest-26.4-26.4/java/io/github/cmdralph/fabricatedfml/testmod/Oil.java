package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** A fluid of the mod's, which is a single one from 26.4 on and carries a boat. */
final class Oil {
	private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, FfmlTest.ID);
	static final DeferredHolder<Fluid, FlowingFluid> FLUID = FLUIDS.register("oil",
			Oil::fluid);

	private Oil() {
	}

	private static FlowingFluid fluid() {
		Fluid.Properties properties = Fluid.Properties.of();
		properties.getExtendedProperties().supportsBoating(true);
		return new BaseFlowingFluid(properties, DrownCheck.OIL);
	}

	static void register(IEventBus modBus) {
		FLUIDS.register(modBus);
	}
}
