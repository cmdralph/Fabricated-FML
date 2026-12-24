package io.github.cmdralph.fabricatedfml.forge.mixin.sections;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.cmdralph.fabricatedfml.forge.ForgeBlockDrawing;
import it.unimi.dsi.fastutil.objects.ReferenceArraySet;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.minecraft.client.renderer.ChunkBufferBuilderPack;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * What Forge does for each block while a chunk is built: the model gets its data and says which layers it draws in, and is
 * asked for its faces once for each. The game's method stays for Fabric API's renderer, which draws the models it calls
 * not vanilla; the others are drawn here as Forge draws them, and the game is told there is nothing left to draw.
 */
@Mixin(targets = "net.minecraft.client.renderer.chunk.ChunkRenderDispatcher$RenderChunk$RebuildTask")
abstract class RebuildTaskMixin {
	@ModifyExpressionValue(method = "compile", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;getRenderShape()Lnet/minecraft/world/level/block/RenderShape;"))
	private RenderShape ffml$layers(RenderShape shape, @Local(ordinal = 0) BlockState state, @Local(ordinal = 2) BlockPos pos,
			@Local RenderChunkRegion region, @Local PoseStack pose, @Local RandomSource random,
			@Local BlockRenderDispatcher dispatcher, @Local ReferenceArraySet<RenderType> started,
			@Local(argsOnly = true) ChunkBufferBuilderPack builders) {
		if (shape != RenderShape.MODEL) return shape;
		BakedModel model = dispatcher.getBlockModel(state);
		if (!((FabricBakedModel) model).isVanillaAdapter()) return shape;
		ModelData data = model.getModelData(region, pos, state, ((CompileTaskAccess) this).ffml$modelData(pos));
		random.setSeed(state.getSeed(pos));
		for (RenderType layer : model.getRenderTypes(state, random, data)) {
			BufferBuilder builder = builders.builder(layer);
			// As the game's own method for beginning a layer, which is its section's.
			if (started.add(layer)) builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
			pose.pushPose();
			pose.translate((float) (pos.getX() & 15), (float) (pos.getY() & 15), (float) (pos.getZ() & 15));
			((ForgeBlockDrawing) dispatcher).renderBatched(state, pos, region, pose, builder, true, random, data, layer);
			pose.popPose();
		}
		return RenderShape.INVISIBLE;
	}
}
