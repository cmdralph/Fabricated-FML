package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.OptionalDouble;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.cmdralph.fabricatedfml.neoforge.SilentFluid;
import net.fabricmc.fabric.api.block.v1.fluid.FabricFluid;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.ExtendedFluidProperties;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** What a Fabric mod's fluid answers to NeoForge: what the game's tags and Fabric API say of it. */
@Mixin(Fluid.class)
abstract class FluidMixin {
	private @Nullable SilentFluid ffml$silent;
	private boolean ffml$known;

	@ModifyReturnValue(method = "getExtendedProperties", at = @At("RETURN"))
	private ExtendedFluidProperties ffml$byTags(ExtendedFluidProperties own) {
		SilentFluid silent = ffml$silent(own);
		return silent == null ? own : silent.properties();
	}

	/** Whose fluid it is shows in its name, so nothing is settled before it is registered. */
	@SuppressWarnings("deprecation")
	private @Nullable SilentFluid ffml$silent(ExtendedFluidProperties own) {
		Fluid fluid = (Fluid) (Object) this;
		if (!ffml$known && fluid.builtInRegistryHolder().isBound()) {
			ffml$silent = SilentFluid.of(fluid, own);
			ffml$known = true;
		}
		return ffml$silent;
	}

	/** The tag of water already counts for a fluid that says nothing. One that says no in spite of it is believed. */
	@SuppressWarnings("deprecation")
	public boolean supportsBoating(AbstractBoat boat) {
		Fluid fluid = (Fluid) (Object) this;
		return fluid.getExtendedProperties().supportsBoating()
				|| !fluid.builtInRegistryHolder().is(FluidTags.WATER) && ((FabricFluid) fluid).canSupportBoats(boat);
	}

	/** An item falls through a fluid that is neither water nor lava, unless Fabric API is told otherwise. */
	public void setItemMovement(ItemEntity item) {
		Fluid fluid = (Fluid) (Object) this;
		ExtendedFluidProperties properties = fluid.getExtendedProperties();
		OptionalDouble multiplier = fluid == Fluids.EMPTY ? OptionalDouble.empty()
				: ffml$silent != null && ffml$silent.isNeither() ? ((FabricFluid) fluid).getItemEntityMovementMultiplier(item)
				: OptionalDouble.of(properties.getItemMovementMultiplier());
		if (multiplier.isPresent()) item.setFluidMovement(multiplier.getAsDouble());
		else item.setDeltaMovement(item.getDeltaMovement().add(0, -item.getGravity(), 0));
	}
}
