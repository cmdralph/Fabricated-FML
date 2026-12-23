package io.github.cmdralph.fabricatedfml.neoforge.mixin.effects;

import java.util.HashMap;
import java.util.Map;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.EventHooks;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Mods' say over effects where the game's method stays: {@code MobEffectEvent.Remove} for each effect when all are
 * removed, and {@code Applicable} when one is forced on. The priority puts the first around Fabric API's own refusals.
 */
@Mixin(value = LivingEntity.class, priority = 1100)
abstract class LivingEntityMixin {
	@Shadow
	@Final
	private Map<Holder<MobEffect>, MobEffectInstance> activeEffects;

	@WrapOperation(method = "removeAllEffects", at = @At(value = "INVOKE", target = "Ljava/util/Map;clear()V"))
	private void ffml$keepRefused(Map<?, ?> effects, Operation<Void> original, @Local Map<Holder<MobEffect>, MobEffectInstance> removed) {
		Map<Holder<MobEffect>, MobEffectInstance> kept = new HashMap<>();

		activeEffects.forEach((effect, instance) -> {
			if (EventHooks.onEffectRemoved((LivingEntity) (Object) this, instance)) {
				kept.put(effect, instance);
			}
		});

		original.call(effects);
		activeEffects.putAll(kept);
		// What stays isn't told that it ended.
		removed.keySet().removeAll(kept.keySet());
	}

	@WrapOperation(method = "forceAddEffect", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/LivingEntity;canBeAffected(Lnet/minecraft/world/effect/MobEffectInstance;)Z"))
	private boolean ffml$applicable(LivingEntity entity, MobEffectInstance effect, Operation<Boolean> original,
			@Local(argsOnly = true) @Nullable Entity source) {
		// NeoForge's asks canBeAffected itself, unless a mod has answered.
		return CommonHooks.canMobEffectBeApplied(entity, effect, source);
	}
}
