package io.github.cmdralph.fabricatedfml.neoforge.mixin.underfoot;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge asks the block an entity lands on for its own effects before the game sends its particles. The game's method
 * stays, for Fabric API's change to those particles.
 */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
	@WrapOperation(method = "checkFallDamage", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I"))
	private int ffml$landing(ServerLevel level, ParticleOptions particle, double x, double y, double z, int count,
			double xSpread, double ySpread, double zSpread, double speed, Operation<Integer> original,
			@Local(argsOnly = true) BlockState state, @Local(argsOnly = true) BlockPos pos) {
		if (state.addLandingEffects(level, pos, state, (LivingEntity) (Object) this, count)) return 0;
		return original.call(level, particle, x, y, z, count, xSpread, ySpread, zSpread, speed);
	}
}
