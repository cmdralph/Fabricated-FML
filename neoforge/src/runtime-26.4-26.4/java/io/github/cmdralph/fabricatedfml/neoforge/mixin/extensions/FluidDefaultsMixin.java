package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.OptionalDouble;

import io.github.cmdralph.fabricatedfml.neoforge.SilentFluid;
import net.fabricmc.fabric.api.block.v1.fluid.FabricFluid;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.extensions.IFluidExtension;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

/**
 * What Fabric API is told of a fluid counts where NeoForge asks. This is in NeoForge's interface and not in the game's
 * fluid, where it would go before the answers that a mod's fluid has from an interface of the mod's.
 */
@Mixin(value = IFluidExtension.class, remap = false)
interface FluidDefaultsMixin {
	/**
	 * @author Fabricated-FML
	 * @reason The tag of water already counts for a fluid that says nothing. One that says no in spite of it is believed.
	 */
	@Overwrite
	@SuppressWarnings("deprecation")
	default boolean supportsBoating(AbstractBoat boat) {
		Fluid fluid = (Fluid) this;
		return fluid.getExtendedProperties().supportsBoating()
				|| !fluid.builtInRegistryHolder().is(FluidTags.WATER) && ((FabricFluid) fluid).canSupportBoats(boat);
	}

	/**
	 * @author Fabricated-FML
	 * @reason An item falls through a fluid that is neither water nor lava, unless Fabric API is told otherwise.
	 */
	@Overwrite
	default void setItemMovement(ItemEntity item) {
		Fluid fluid = (Fluid) this;
		if (fluid != Fluids.EMPTY) {
			if (!((SilentFluid.Asked) fluid).ffml$isNeither()) {
				item.setFluidMovement(fluid.getExtendedProperties().getItemMovementMultiplier());
				return;
			}
			OptionalDouble multiplier = ((FabricFluid) fluid).getItemEntityMovementMultiplier(item);
			if (multiplier.isPresent()) {
				item.setFluidMovement(multiplier.getAsDouble());
				return;
			}
		}
		item.setDeltaMovement(item.getDeltaMovement().add(0, -item.getGravity(), 0));
	}
}
