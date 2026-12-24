package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Forge's methods for drawing one block go to its renderer's added method, where Fabric API's renderer does not look. A
 * model Fabric API calls not vanilla is drawn by the game's method instead, which it draws such a model in.
 */
@Mixin(BlockRenderDispatcher.class)
abstract class BlockRenderDispatcherMixin {
	// A redirect, since this is called for every block of a chunk and must make nothing.
	@Redirect(method = {
			"renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;Lnet/minecraftforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V",
			"renderBreakingTexture(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraftforge/client/model/data/ModelData;)V"},
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/block/ModelBlockRenderer;tesselateBlock(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/client/resources/model/BakedModel;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;JILnet/minecraftforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V"))
	private void ffml$fabricModel(ModelBlockRenderer renderer, BlockAndTintGetter level, BakedModel model, BlockState state,
			BlockPos pos, PoseStack pose, VertexConsumer consumer, boolean cull, RandomSource random, long seed, int overlay,
			ModelData data, RenderType layer) {
		if (((FabricBakedModel) model).isVanillaAdapter()) {
			((TesselateInvoker) renderer).ffml$tesselate(level, model, state, pos, pose, consumer, cull, random, seed, overlay, data, layer);
		} else {
			renderer.tesselateBlock(level, model, state, pos, pose, consumer, cull, random, seed, overlay);
		}
	}
}
