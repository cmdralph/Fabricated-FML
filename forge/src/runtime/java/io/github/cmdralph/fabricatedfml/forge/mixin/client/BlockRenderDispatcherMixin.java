package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.cmdralph.fabricatedfml.forge.FabricModels;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A single block, as the cracks on one or what a mod draws itself: {@link FabricModels}.
 */
// The class in Intermediary and nothing renamed: Forge's method or field is in no mapping, which the renaming would report.
@Mixin(targets = "net.minecraft.class_776", remap = false)
abstract class BlockRenderDispatcherMixin {
	// Makes nothing, since this is called for every block of a chunk.
	@WrapWithCondition(method = {
			"renderBatched(Lnet/minecraft/class_2680;Lnet/minecraft/class_2338;Lnet/minecraft/class_1920;Lnet/minecraft/class_4587;Lnet/minecraft/class_4588;ZLnet/minecraft/class_5819;Lnet/minecraftforge/client/model/data/ModelData;Lnet/minecraft/class_1921;)V",
			"renderBreakingTexture(Lnet/minecraft/class_2680;Lnet/minecraft/class_2338;Lnet/minecraft/class_1920;Lnet/minecraft/class_4587;Lnet/minecraft/class_4588;Lnet/minecraftforge/client/model/data/ModelData;)V"},
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/class_778;tesselateBlock(Lnet/minecraft/class_1920;Lnet/minecraft/class_1087;Lnet/minecraft/class_2680;Lnet/minecraft/class_2338;Lnet/minecraft/class_4587;Lnet/minecraft/class_4588;ZLnet/minecraft/class_5819;JILnet/minecraftforge/client/model/data/ModelData;Lnet/minecraft/class_1921;)V"))
	private boolean ffml$fabricModel(ModelBlockRenderer renderer, BlockAndTintGetter level, BakedModel model, BlockState state,
			BlockPos pos, PoseStack pose, VertexConsumer consumer, boolean cull, RandomSource random, long seed, int overlay,
			ModelData data, RenderType layer) {
		return FabricModels.leaves(renderer, level, model, state, pos, pose, consumer, cull, random, seed, overlay);
	}
}
