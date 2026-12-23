package io.github.cmdralph.fabricatedfml.neoforge.mixin.chunk;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge looks past a removed block entity, and may make a new one, where the game answers that there is none. The game
 * drops it first, which Fabric API tells of; then this looks again.
 */
@Mixin(LevelChunk.class)
abstract class LevelChunkMixin {
	@ModifyReturnValue(method = "getBlockEntity(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/chunk/LevelChunk$EntityCreationType;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
			at = @At("RETURN"))
	private @Nullable BlockEntity ffml$lookAgain(@Nullable BlockEntity found, BlockPos pos, LevelChunk.EntityCreationType creation,
			@Local(ordinal = 0) @Nullable BlockEntity held) {
		return found == null && held != null && held.isRemoved() ? ((LevelChunk) (Object) this).getBlockEntity(pos, creation) : found;
	}
}
