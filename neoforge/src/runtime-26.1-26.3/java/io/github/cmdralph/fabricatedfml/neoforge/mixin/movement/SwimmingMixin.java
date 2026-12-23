package io.github.cmdralph.fabricatedfml.neoforge.mixin.movement;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** An entity swims in the fluids NeoForge's types let it swim in, and starts to where NeoForge's entity says so. */
@Mixin(Entity.class)
abstract class SwimmingMixin {
	@WrapOperation(method = "updateSwimming", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;isInWater()Z"))
	private boolean ffml$goOn(Entity entity, Operation<Boolean> original) {
		return original.call(entity)
				|| entity.getFluidInteraction().isInFluidMatching(entity, (swimmer, type, height) -> swimmer.canSwimInFluidType(type));
	}

	@WrapOperation(method = "updateSwimming", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;setSwimming(Z)V", ordinal = 1))
	private void ffml$start(Entity entity, boolean game, Operation<Void> original) {
		boolean neoforge = entity.isSprinting() && entity.canStartSwimming() && !entity.isPassenger();
		// The game's yes stays for a fluid that isn't water, which only Fabric's registry lets one swim in.
		original.call(entity, neoforge || game && !entity.level().getFluidState(entity.blockPosition()).is(FluidTags.WATER));
	}
}
