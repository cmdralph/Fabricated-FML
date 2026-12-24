package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.extensions.common.IClientBlockExtensions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lets a block say that its particles have no tint. The game asks only whether it is grass, and Fabric API's event answers there. */
@Mixin(TerrainParticle.class)
abstract class TerrainParticleMixin {
	@ModifyExpressionValue(
			method = "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDDLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/world/level/block/Block;)Z"))
	private boolean ffml$isUntinted(boolean isUntinted, @Local(argsOnly = true) ClientLevel level, @Local(argsOnly = true) BlockState state,
			@Local(argsOnly = true) BlockPos pos) {
		return isUntinted || !IClientBlockExtensions.of(state).areBreakingParticlesTinted(state, level, pos);
	}
}
