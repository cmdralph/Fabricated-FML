package io.github.cmdralph.fabricatedfml.neoforge;

import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidType;

/**
 * NeoForge's hooks ask every fluid for its {@code FluidType}, which a Fabric mod's fluid cannot have: it gets the type of
 * water or lava by the game's tags, as the game itself goes by those.
 */
public final class FluidTypes {
	private FluidTypes() {
	}

	/** Whether NeoForge knows the type of the fluid itself: the game's fluids and NeoForge's own. */
	public static boolean isKnown(Fluid fluid) {
		return fluid == Fluids.EMPTY || fluid == Fluids.WATER || fluid == Fluids.FLOWING_WATER || fluid == Fluids.LAVA
				|| fluid == Fluids.FLOWING_LAVA || NeoForgeMod.MILK.isBound() && NeoForgeMod.MILK.value() == fluid
				|| NeoForgeMod.FLOWING_MILK.isBound() && NeoForgeMod.FLOWING_MILK.value() == fluid;
	}

	/** Asked anew each time, as tags come with a world's data and change with it. */
	@SuppressWarnings("deprecation")
	public static FluidType ofTags(Fluid fluid) {
		try {
			if (fluid.builtInRegistryHolder().is(FluidTags.WATER)) return NeoForgeMod.WATER_TYPE.value();
			if (fluid.builtInRegistryHolder().is(FluidTags.LAVA)) return NeoForgeMod.LAVA_TYPE.value();
		} catch (IllegalStateException e) {
			// No tags yet, before the first world's data: nothing says what the fluid is.
		}
		return NeoForgeMod.EMPTY_TYPE.value();
	}
}
