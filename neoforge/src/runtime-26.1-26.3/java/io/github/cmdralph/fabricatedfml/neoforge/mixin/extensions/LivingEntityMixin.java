package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.fluids.FluidType;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A jumping swimmer rises in NeoForge's fluid types too; the game's jumping, which stays, knows water and lava. */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
	@Inject(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getFluidJumpThreshold()D"))
	private void ffml$swimUp(CallbackInfo ci) {
		FluidType fluid = ffml$deepModFluid();

		if (fluid != null) {
			((LivingEntity) (Object) this).jumpInFluid(fluid);
		}
	}

	@WrapOperation(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;jumpFromGround()V"))
	private void ffml$notOffTheBottom(LivingEntity entity, Operation<Void> original) {
		if (ffml$deepModFluid() == null) {
			original.call(entity);
		}
	}

	/** The fluid to swim up in, unless the game handles it or the entity stands shallow enough to jump. */
	@Unique
	private @Nullable FluidType ffml$deepModFluid() {
		LivingEntity self = (LivingEntity) (Object) this;

		if (self.isInWater() || self.isInLava()) {
			return null;
		}

		FluidType fluid = self.getFluidInteraction().getMaxHeightFluidType();
		boolean shallow = fluid.isAir() || self.onGround() && self.getFluidTypeHeight(fluid) <= self.getFluidJumpThreshold();
		return shallow ? null : fluid;
	}
}
