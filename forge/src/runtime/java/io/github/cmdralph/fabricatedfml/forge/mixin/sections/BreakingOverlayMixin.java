package io.github.cmdralph.fabricatedfml.forge.mixin.sections;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.cmdralph.fabricatedfml.forge.ForgeBlockDrawing;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The cracks on a block being broken follow the shape its model data gives it. */
@Mixin(LevelRenderer.class)
abstract class BreakingOverlayMixin {
	@Shadow
	private ClientLevel level;

	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderBreakingTexture(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;)V"))
	private void ffml$modelData(BlockRenderDispatcher dispatcher, BlockState state, BlockPos pos, BlockAndTintGetter getter,
			PoseStack pose, VertexConsumer consumer, Operation<Void> original) {
		ModelData data = level.getModelDataManager().getAt(pos);
		if (data == null) original.call(dispatcher, state, pos, getter, pose, consumer);
		else ((ForgeBlockDrawing) dispatcher).renderBreakingTexture(state, pos, getter, pose, consumer, data);
	}
}
