package io.github.cmdralph.fabricatedfml.neoforge.mixin.movement;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.neoforge.BoatFluids;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.common.extensions.IAbstractBoatExtension;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A boat floats where NeoForge's boat says the fluid carries it, not only in water. A Fabric mod's fluid goes by the
 * game's tag and by what it tells Fabric API, whose mixin this is put around by its priority.
 */
@Mixin(value = AbstractBoat.class, priority = 1100)
abstract class AbstractBoatMixin {
	@WrapOperation(method = {"checkInWater", "isUnderwater"}, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/material/FluidState;is(Lnet/minecraft/tags/TagKey;)Z"))
	private boolean ffml$carries(FluidState fluid, TagKey<Fluid> water, Operation<Boolean> original) {
		return ((IAbstractBoatExtension) this).canBoatInFluid(fluid.typeHolder()) || !BoatFluids.isAnswered(fluid.getType()) && original.call(fluid, water);
	}
}
