package io.github.cmdralph.fabricatedfml.neoforge.mixin.chunk;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * What a chunk section counts as nothing is what NeoForge's block says is empty, not all that is air: a mod's air block
 * must not be swapped for the game's. Fabric API changes the same check, by the game's three kinds of air only.
 */
@Mixin(value = LevelChunkSection.class, priority = 1100)
abstract class LevelChunkSectionMixin {
	@WrapOperation(method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isAir()Z"))
	private boolean ffml$empty(BlockState state, Operation<Boolean> original) {
		return state.isEmpty();
	}
}
