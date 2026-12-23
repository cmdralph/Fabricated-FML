package io.github.cmdralph.fabricatedfml.neoforge.mixin.breathing;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge's breathing does the tick's work on the air supply, so that {@code LivingBreatheEvent} and
 * {@code LivingDrownEvent} are posted. The game's own changes to the air supply are left out then. An eye in a fluid that
 * only Fabric's registry lets one drown in stays the game's, as NeoForge knows nothing of it. The priority puts this around
 * Fabric's change of the same call.
 */
@Mixin(value = LivingEntity.class, priority = 1100)
abstract class LivingEntityMixin {
	@Shadow
	protected abstract int decreaseAirSupply(int air);

	@Shadow
	protected abstract int increaseAirSupply(int air);

	@WrapOperation(method = "baseTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isEyeInFluid(Lnet/minecraft/tags/TagKey;)Z"))
	private boolean ffml$breathe(LivingEntity entity, TagKey<Fluid> water, Operation<Boolean> original, @Share("breathed") LocalBooleanRef breathed) {
		if (original.call(entity, water) && !entity.isEyeInFluid(water)) {
			return true;
		}

		int air = entity.getAirSupply();
		CommonHooks.onLivingBreathe(entity, (ServerLevel) entity.level(), air - decreaseAirSupply(air), increaseAirSupply(air) - air);
		breathed.set(true);
		return false;
	}

	@WrapWithCondition(method = "baseTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;setAirSupply(I)V"))
	private boolean ffml$setByTheGame(LivingEntity entity, int air, @Share("breathed") LocalBooleanRef breathed) {
		return !breathed.get();
	}
}
