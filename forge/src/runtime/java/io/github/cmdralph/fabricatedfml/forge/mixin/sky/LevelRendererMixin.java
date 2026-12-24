package io.github.cmdralph.fabricatedfml.forge.mixin.sky;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forge sets the sky's fog before it asks a dimension for a sky of its own, the game only as it draws its sky, so that a
 * mod's sky that does not ask for that fog itself was drawn with fog off.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	/** For the game's own sky this changes nothing: setting that fog is the first thing it does. */
	@Inject(method = "renderSky", at = @At("HEAD"))
	private void ffml$skyFog(PoseStack poseStack, Matrix4f projectionMatrix, float partialTick, Camera camera, boolean isFoggy,
			Runnable setupFog, CallbackInfo ci) {
		setupFog.run();
	}
}
