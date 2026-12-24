package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.cmdralph.fabricatedfml.forge.ClientUnloads;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge makes a new block entity in the place of one that is marked removed, where the game gives none. Fabric API's
 * unload events are on the game's way of dropping the old one, so they are posted here.
 */
@Mixin(LevelChunk.class)
abstract class LevelChunkMixin {
	@ModifyExpressionValue(method = "getBlockEntity(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/chunk/LevelChunk$EntityCreationType;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
			at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"))
	private Object ffml$dropRemoved(Object found, BlockPos pos) {
		if (!(found instanceof BlockEntity entity) || !entity.isRemoved()) {
			return found;
		}

		LevelChunk chunk = (LevelChunk) (Object) this;
		chunk.getBlockEntities().remove(pos);

		if (chunk.getLevel() instanceof ServerLevel server) {
			ServerBlockEntityEvents.BLOCK_ENTITY_UNLOAD.invoker().onUnload(entity, server);
		} else if (chunk.getLevel().isClientSide) {
			ClientUnloads.blockEntity(entity, chunk.getLevel());
		}

		return null;
	}
}
