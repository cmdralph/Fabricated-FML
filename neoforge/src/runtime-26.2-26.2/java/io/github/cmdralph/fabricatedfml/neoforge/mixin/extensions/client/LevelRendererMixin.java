package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge's events of the main pass, posted from the game's, which Fabric API's events need kept. The model view is the
 * one NeoForge's own call without it passes.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Shadow
	@Final
	private LevelRenderState levelRenderState;
	@Shadow
	@Final
	private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;

	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", ordinal = 0, shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/blaze3d/textures/GpuSampler;)V"))
	private void ffml$afterOpaqueBlocks(CallbackInfo ci) {
		NeoForge.EVENT_BUS.post(new RenderLevelStageEvent.AfterOpaqueBlocks((LevelRenderer) (Object) this, levelRenderState, null,
				RenderSystem.getModelViewStack(), visibleSections));
	}

	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeSolid()V"))
	private void ffml$afterOpaqueFeatures(CallbackInfo ci) {
		NeoForge.EVENT_BUS.post(new RenderLevelStageEvent.AfterOpaqueFeatures((LevelRenderer) (Object) this, levelRenderState, null,
				RenderSystem.getModelViewStack(), visibleSections));
	}

	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeTranslucent()V"))
	private void ffml$afterTranslucentFeatures(CallbackInfo ci) {
		NeoForge.EVENT_BUS.post(new RenderLevelStageEvent.AfterTranslucentFeatures((LevelRenderer) (Object) this, levelRenderState, null,
				RenderSystem.getModelViewStack(), visibleSections));
	}

	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", ordinal = 1, shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/blaze3d/textures/GpuSampler;)V"))
	private void ffml$afterTranslucentBlocks(CallbackInfo ci) {
		NeoForge.EVENT_BUS.post(new RenderLevelStageEvent.AfterTranslucentBlocks((LevelRenderer) (Object) this, levelRenderState, null,
				RenderSystem.getModelViewStack(), visibleSections));
	}

	@Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeTranslucentAfterTerrain()V"))
	private void ffml$afterTranslucentParticles(CallbackInfo ci) {
		NeoForge.EVENT_BUS.post(new RenderLevelStageEvent.AfterTranslucentParticles((LevelRenderer) (Object) this, levelRenderState, null,
				RenderSystem.getModelViewStack(), visibleSections));
	}
}
