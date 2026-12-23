package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** A fluid of the mod's, which is a single one from 26.4 on. */
final class Oil {
	private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, FfmlTest.ID);
	static final DeferredHolder<Fluid, FlowingFluid> FLUID = FLUIDS.register("oil",
			() -> new BaseFlowingFluid(Fluid.Properties.of(), DrownCheck.OIL));

	private Oil() {
	}

	static void register(IEventBus modBus) {
		FLUIDS.register(modBus);
	}
}
