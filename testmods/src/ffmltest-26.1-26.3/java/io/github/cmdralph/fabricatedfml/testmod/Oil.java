package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** A fluid of the mod's, which has a type up to 26.3 and carries a boat. */
final class Oil {
	private static final DeferredRegister<FluidType> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, FfmlTest.ID);
	private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, FfmlTest.ID);
	private static final DeferredHolder<FluidType, FluidType> TYPE = TYPES.register("oil", () -> new FluidType(FluidType.Properties.create().supportsBoating(true)));
	static final DeferredHolder<Fluid, FlowingFluid> FLUID = FLUIDS.register("oil", () -> new BaseFlowingFluid.Source(properties()));
	private static final DeferredHolder<Fluid, FlowingFluid> FLOWING = FLUIDS.register("flowing_oil", () -> new BaseFlowingFluid.Flowing(properties()));

	private Oil() {
	}

	private static BaseFlowingFluid.Properties properties() {
		return new BaseFlowingFluid.Properties(TYPE, FLUID, FLOWING).block(DrownCheck.OIL);
	}

	static void register(IEventBus modBus) {
		TYPES.register(modBus);
		FLUIDS.register(modBus);
	}
}
