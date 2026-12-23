package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NeoForge's events of the main pass, posted from the game's, which Fabric API's events need kept. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Shadow
	@Final
	private LevelRenderState levelRenderState;
	@Shadow
	@Final
	private SubmitNodeStorage submitNodeStorage;

	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", ordinal = 0, shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/blaze3d/textures/GpuSampler;)V"))
	private void ffml$afterOpaqueBlocks(CallbackInfo ci, @Local(argsOnly = true) Matrix4fc modelView) {
		LevelRenderer self = (LevelRenderer) (Object) this;
		NeoForge.EVENT_BUS.post(new RenderLevelStageEvent.AfterOpaqueBlocks(self, levelRenderState, null, modelView, self.getRenderableSections()));
	}

	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/LevelRenderer;submitBlockDestroyAnimation(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/LevelRenderState;)V"))
	private void ffml$submitCustomGeometry(CallbackInfo ci, @Local(name = "poseStack") PoseStack poseStack) {
		NeoForge.EVENT_BUS.post(new SubmitCustomGeometryEvent(levelRenderState, submitNodeStorage, poseStack,
				((LevelRenderer) (Object) this).getRenderableSections()));
	}

	/** The first end of a batch follows the solid features. */
	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", ordinal = 0, shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endBatch()V"))
	private void ffml$afterOpaqueFeatures(CallbackInfo ci, @Local(name = "poseStack") PoseStack poseStack,
			@Local(argsOnly = true) Matrix4fc modelView) {
		LevelRenderer self = (LevelRenderer) (Object) this;
		NeoForge.EVENT_BUS.post(new RenderLevelStageEvent.AfterOpaqueFeatures(self, levelRenderState, poseStack, modelView, self.getRenderableSections()));
	}

	/** The second and third follow the translucent features. */
	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", ordinal = 2, shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endBatch()V"))
	private void ffml$afterTranslucentFeatures(CallbackInfo ci, @Local(name = "poseStack") PoseStack poseStack,
			@Local(argsOnly = true) Matrix4fc modelView) {
		LevelRenderer self = (LevelRenderer) (Object) this;
		NeoForge.EVENT_BUS.post(new RenderLevelStageEvent.AfterTranslucentFeatures(self, levelRenderState, poseStack, modelView, self.getRenderableSections()));
	}

	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", ordinal = 1, shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/blaze3d/textures/GpuSampler;)V"))
	private void ffml$afterTranslucentBlocks(CallbackInfo ci, @Local(name = "poseStack") PoseStack poseStack,
			@Local(argsOnly = true) Matrix4fc modelView) {
		LevelRenderer self = (LevelRenderer) (Object) this;
		NeoForge.EVENT_BUS.post(new RenderLevelStageEvent.AfterTranslucentBlocks(self, levelRenderState, poseStack, modelView, self.getRenderableSections()));
	}

	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/state/level/ParticlesRenderState;reset()V"))
	private void ffml$afterTranslucentParticles(CallbackInfo ci, @Local(name = "poseStack") PoseStack poseStack,
			@Local(argsOnly = true) Matrix4fc modelView) {
		LevelRenderer self = (LevelRenderer) (Object) this;
		NeoForge.EVENT_BUS.post(new RenderLevelStageEvent.AfterTranslucentParticles(self, levelRenderState, poseStack, modelView, self.getRenderableSections()));
	}
}
