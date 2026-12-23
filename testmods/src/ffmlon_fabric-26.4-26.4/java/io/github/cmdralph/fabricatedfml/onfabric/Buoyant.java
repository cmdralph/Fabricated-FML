package io.github.cmdralph.fabricatedfml.onfabric;

import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.neoforged.neoforge.common.extensions.IFluidExtension;

/** An answer that several fluids of a mod may share. */
interface Buoyant extends IFluidExtension {
	@Override
	default boolean supportsBoating(AbstractBoat boat) {
		return true;
	}
}
