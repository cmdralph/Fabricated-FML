package io.github.cmdralph.fabricatedfml.forge.mixin.sections;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The methods Forge adds for drawing a block with its model data. */
@Mixin(BlockRenderDispatcher.class)
public interface BlockDrawingInvoker {
	@Invoker(value = "renderBatched", remap = false)
	void ffml$renderBatched(BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack pose, VertexConsumer consumer,
			boolean cull, RandomSource random, ModelData data, RenderType layer);

	@Invoker(value = "renderBreakingTexture", remap = false)
	void ffml$renderBreakingTexture(BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack pose,
			VertexConsumer consumer, ModelData data);
}
