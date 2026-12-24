package io.github.cmdralph.fabricatedfml.testmod.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.cmdralph.fabricatedfml.testmod.ViewCheck;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Inject(method = "renderHitOutline", at = @At("HEAD"))
	private void ffmltest$outline(PoseStack poseStack, VertexConsumer consumer, Entity entity, double x, double y, double z,
			BlockPos pos, BlockState state, CallbackInfo info) {
		ViewCheck.outlined();
	}
}
