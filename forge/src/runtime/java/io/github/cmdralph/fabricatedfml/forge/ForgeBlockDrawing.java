package io.github.cmdralph.fabricatedfml.forge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;

/**
 * The methods Forge adds to the game's block renderer for drawing a block with its model data. Forge's own are what
 * implements them; a mixin only says that the renderer has them, so that they can be called.
 */
public interface ForgeBlockDrawing {
	void renderBatched(BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack pose, VertexConsumer consumer,
			boolean cull, RandomSource random, ModelData data, RenderType layer);

	void renderBreakingTexture(BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack pose, VertexConsumer consumer,
			ModelData data);
}
