package io.github.cmdralph.fabricatedfml.forge;

import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.fluids.FluidType;

/**
 * Forge's hooks ask every fluid for its {@code FluidType}, which a Fabric mod's fluid cannot have: it gets the type of water
 * or lava by the game's tags, as the game itself goes by those.
 */
public final class FluidTypes {
	private FluidTypes() {
	}

	/** Whether Forge knows the type of the fluid itself: the game's fluids and Forge's own. */
	public static boolean isKnown(Fluid fluid) {
		return fluid == Fluids.EMPTY || fluid == Fluids.WATER || fluid == Fluids.FLOWING_WATER || fluid == Fluids.LAVA
				|| fluid == Fluids.FLOWING_LAVA || ForgeMod.MILK.isPresent() && ForgeMod.MILK.get() == fluid
				|| ForgeMod.FLOWING_MILK.isPresent() && ForgeMod.FLOWING_MILK.get() == fluid;
	}

	/** Asked anew each time, as tags come with a world's data and change with it. */
	@SuppressWarnings("deprecation")
	public static FluidType ofTags(Fluid fluid) {
		try {
			if (fluid.builtInRegistryHolder().is(FluidTags.WATER)) return ForgeMod.WATER_TYPE.get();
			if (fluid.builtInRegistryHolder().is(FluidTags.LAVA)) return ForgeMod.LAVA_TYPE.get();
		} catch (IllegalStateException e) {
			// No tags yet, before the first world's data: nothing says what the fluid is.
		}
		return ForgeMod.EMPTY_TYPE.get();
	}
}
