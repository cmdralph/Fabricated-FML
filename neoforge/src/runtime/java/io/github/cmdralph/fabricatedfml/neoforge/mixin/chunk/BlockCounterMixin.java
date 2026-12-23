package io.github.cmdralph.fabricatedfml.neoforge.mixin.chunk;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The count of a whole section, as of a loaded chunk, agrees with the count of each block set. */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunkSection$1BlockCounter")
abstract class BlockCounterMixin {
	@WrapOperation(method = "accept(Lnet/minecraft/world/level/block/state/BlockState;I)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isAir()Z"))
	private boolean ffml$empty(BlockState state, Operation<Boolean> original) {
		return state.isEmpty();
	}
}
