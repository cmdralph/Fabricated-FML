package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * NeoForge asks an entity whether each fluid it is in pushes it. The game's method stays, for Fabric API's change to it,
 * and a fluid that doesn't push adds nothing to the current there.
 */
@Mixin(EntityFluidInteraction.class)
abstract class EntityFluidInteractionMixin {
	@WrapWithCondition(method = "update(Lnet/minecraft/world/entity/Entity;Z)Z", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityFluidInteraction$CurrentAccumulator;accumulate(Lnet/minecraft/world/phys/Vec3;)V"))
	private boolean ffml$pushes(@Coerce Object current, Vec3 flow, @Local(argsOnly = true) Entity entity,
			@Local(name = "fluidState") FluidState state) {
		return entity.isPushedByFluid(state.getType());
	}
}
