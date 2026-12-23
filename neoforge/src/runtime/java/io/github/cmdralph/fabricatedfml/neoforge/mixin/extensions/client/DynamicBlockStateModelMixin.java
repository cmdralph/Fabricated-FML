package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.client.renderer.v1.model.FabricBlockStateModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.DynamicBlockStateModel;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Fabric API's renderer asks a model for its quads through {@code emitQuads}, whose default drops the level, the position
 * and the state that NeoForge's models render by.
 */
@Mixin(DynamicBlockStateModel.class)
interface DynamicBlockStateModelMixin extends FabricBlockStateModel {
	@Override
	default void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random,
			Predicate<@Nullable Direction> cullTest) {
		// Leaves drawn without cutout are opaque, as Fabric API's default has them.
		boolean opaque = ModelBlockRenderer.forceOpaque(Minecraft.getInstance().options.cutoutLeaves().get(), state);

		if (opaque) {
			emitter.pushTransform(quad -> {
				quad.chunkLayer(ChunkSectionLayer.SOLID);
				return true;
			});
		}

		List<BlockStateModelPart> parts = new ArrayList<>();
		((DynamicBlockStateModel) this).collectParts(level, pos, state, random, parts);

		for (BlockStateModelPart part : parts) {
			part.emitQuads(emitter, cullTest);
		}

		if (opaque) {
			emitter.popTransform();
		}
	}
}
