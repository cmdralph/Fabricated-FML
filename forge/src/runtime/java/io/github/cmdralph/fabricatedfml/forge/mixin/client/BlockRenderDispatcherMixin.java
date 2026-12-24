package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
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
 * Forge's methods for drawing one block go to its renderer's added method, where Fabric API's renderer does not look. A
 * model Fabric API calls not vanilla is drawn by the game's method instead, which it draws such a model in.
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
		if (((FabricBakedModel) model).isVanillaAdapter()) return true;
		renderer.tesselateBlock(level, model, state, pos, pose, consumer, cull, random, seed, overlay);
		return false;
	}
}
