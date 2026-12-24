package io.github.cmdralph.fabricatedfml.forge.mixin.levelstages;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forge's level stages, highlight events and custom outlines, in the game's drawing of the level, which stays for Fabric
 * API's own events. The stages of the chunk layers and the one after the whole level come from Forge's own methods.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Unique
	private static final String RENDER = "renderLevel";

	@Shadow
	@Final
	private Minecraft minecraft;

	@Shadow
	@Final
	private RenderBuffers renderBuffers;

	@Shadow
	private PostChain entityEffect;

	/** Whether anything glows this frame, in which case the game draws the outlines itself. */
	@Unique
	private boolean ffml$glowing;

	/** Whether a mod draws an outline of its own this frame. */
	@Unique
	private boolean ffml$ownOutline;

	@Inject(method = RENDER, at = @At("HEAD"))
	private void ffml$newFrame(CallbackInfo ci) {
		ffml$glowing = false;
		ffml$ownOutline = false;
	}

	@Unique
	private void ffml$stage(RenderLevelStageEvent.Stage stage, PoseStack pose, Matrix4f projection, Camera camera) {
		LevelRenderer renderer = (LevelRenderer) (Object) this;
		ForgeHooksClient.dispatchRenderStage(stage, renderer, pose, projection, renderer.getTicks(), camera, renderer.getFrustum());
	}

	@Inject(method = RENDER, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/LevelRenderer;renderSky(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;FLnet/minecraft/client/Camera;ZLjava/lang/Runnable;)V"))
	private void ffml$afterSky(PoseStack pose, float partialTick, long finishNanos, boolean outline, Camera camera,
			GameRenderer gameRenderer, LightTexture light, Matrix4f projection, CallbackInfo ci) {
		ffml$stage(RenderLevelStageEvent.Stage.AFTER_SKY, pose, projection, camera);
	}

	@Inject(method = RENDER, at = @At(value = "INVOKE_STRING", args = "ldc=blockentities",
			target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V"))
	private void ffml$afterEntities(PoseStack pose, float partialTick, long finishNanos, boolean outline, Camera camera,
			GameRenderer gameRenderer, LightTexture light, Matrix4f projection, CallbackInfo ci) {
		ffml$stage(RenderLevelStageEvent.Stage.AFTER_ENTITIES, pose, projection, camera);
	}

	@Inject(method = RENDER, at = @At(value = "INVOKE_STRING", args = "ldc=destroyProgress",
			target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V"))
	private void ffml$afterBlockEntities(PoseStack pose, float partialTick, long finishNanos, boolean outline, Camera camera,
			GameRenderer gameRenderer, LightTexture light, Matrix4f projection, CallbackInfo ci) {
		// The game draws the outlines when something glows; a mod's own needs them drawn when nothing does.
		if (ffml$ownOutline && !ffml$glowing) {
			entityEffect.process(partialTick);
			RenderTarget main = minecraft.getMainRenderTarget();
			main.bindWrite(false);
		}
		ffml$stage(RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES, pose, projection, camera);
	}

	@Inject(method = RENDER, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/particle/ParticleEngine;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;F)V"))
	private void ffml$afterParticles(PoseStack pose, float partialTick, long finishNanos, boolean outline, Camera camera,
			GameRenderer gameRenderer, LightTexture light, Matrix4f projection, CallbackInfo ci) {
		ffml$stage(RenderLevelStageEvent.Stage.AFTER_PARTICLES, pose, projection, camera);
	}

	@Inject(method = RENDER, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/LevelRenderer;renderSnowAndRain(Lnet/minecraft/client/renderer/LightTexture;FDDD)V"))
	private void ffml$afterWeather(PoseStack pose, float partialTick, long finishNanos, boolean outline, Camera camera,
			GameRenderer gameRenderer, LightTexture light, Matrix4f projection, CallbackInfo ci) {
		ffml$stage(RenderLevelStageEvent.Stage.AFTER_WEATHER, pose, projection, camera);
	}

	@WrapWithCondition(method = RENDER, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;renderHitOutline(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"))
	private boolean ffml$blockHighlight(LevelRenderer renderer, PoseStack pose, VertexConsumer consumer, Entity entity,
			double x, double y, double z, BlockPos pos, BlockState state) {
		return !ForgeHooksClient.onDrawHighlight(renderer, minecraft.gameRenderer.getMainCamera(), minecraft.hitResult,
				minecraft.getFrameTime(), pose, renderBuffers.bufferSource());
	}

	/** Forge tells of an outlined entity too, which the game draws no outline of. */
	@Inject(method = RENDER, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/debug/DebugRenderer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;DDD)V"))
	private void ffml$entityHighlight(PoseStack pose, float partialTick, long finishNanos, boolean outline, Camera camera,
			GameRenderer gameRenderer, LightTexture light, Matrix4f projection, CallbackInfo ci) {
		HitResult hit = minecraft.hitResult;
		if (outline && hit != null && hit.getType() == HitResult.Type.ENTITY) {
			ForgeHooksClient.onDrawHighlight((LevelRenderer) (Object) this, camera, hit, partialTick, pose, renderBuffers.bufferSource());
		}
	}

	// Looked at as the game passes them on, which makes nothing for each entity and block entity.
	@ModifyArg(method = RENDER, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/Minecraft;shouldEntityAppearGlowing(Lnet/minecraft/world/entity/Entity;)Z"))
	private Entity ffml$entityOutline(Entity entity) {
		if (entity.hasCustomOutlineRendering(minecraft.player)) ffml$ownOutline = true;
		return entity;
	}

	@ModifyExpressionValue(method = RENDER, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/Minecraft;shouldEntityAppearGlowing(Lnet/minecraft/world/entity/Entity;)Z"))
	private boolean ffml$glows(boolean glows) {
		if (glows) ffml$glowing = true;
		return glows;
	}

	@ModifyArg(method = RENDER, index = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
	private BlockEntity ffml$blockEntityOutline(BlockEntity blockEntity) {
		// The game has made the post effect only where it shows outlines.
		if (entityEffect != null && blockEntity.hasCustomOutlineRendering(minecraft.player)) ffml$ownOutline = true;
		return blockEntity;
	}

	/** As Forge: the player is drawn too while the game looks through another entity's eyes, unless spectating. */
	@ModifyExpressionValue(method = RENDER, at = @At(value = "INVOKE", ordinal = 3,
			target = "Lnet/minecraft/client/Camera;getEntity()Lnet/minecraft/world/entity/Entity;"))
	private Entity ffml$ownPlayer(Entity viewing) {
		// Compared only with the local player.
		LocalPlayer player = minecraft.player;
		return player != null && !player.isSpectator() ? player : viewing;
	}
}
