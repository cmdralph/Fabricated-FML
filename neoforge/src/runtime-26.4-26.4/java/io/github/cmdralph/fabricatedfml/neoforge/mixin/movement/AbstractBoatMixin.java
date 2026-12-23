package io.github.cmdralph.fabricatedfml.neoforge.mixin.movement;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.common.extensions.IAbstractBoatExtension;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A boat floats where NeoForge's boat says the fluid carries it, not only in water. The priority puts this around Fabric
 * API's addition of its own fluids, for which every boat floats in water, and around Fabric mods' that say so of lava.
 */
@Mixin(value = AbstractBoat.class, priority = 1100)
abstract class AbstractBoatMixin {
	@WrapOperation(method = {"checkInWater", "isUnderwater"}, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/material/FluidState;is(Lnet/minecraft/tags/TagKey;)Z"))
	private boolean ffml$carries(FluidState fluid, TagKey<Fluid> water, Operation<Boolean> original) {
		return ((IAbstractBoatExtension) this).canBoatInFluid(fluid.typeHolder()) || !fluid.is(water) && original.call(fluid, water);
	}
}
