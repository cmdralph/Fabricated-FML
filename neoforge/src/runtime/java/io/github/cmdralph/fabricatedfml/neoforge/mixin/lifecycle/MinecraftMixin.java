package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import io.github.cmdralph.fabricatedfml.neoforge.ClientLifecycle;
import io.github.cmdralph.fabricatedfml.neoforge.Lifecycle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** As {@link MainMixin}: Fabric freezes the registries at the same call. */
@Mixin(value = Minecraft.class, priority = 500)
abstract class MinecraftMixin {
	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/lang/Thread;currentThread()Ljava/lang/Thread;"))
	private void ffml$beforeFreeze(GameConfig config, CallbackInfo info) {
		Lifecycle.beforeFreeze();
	}

	@Inject(method = "<init>", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/GameRenderer;registerPanoramaTextures(Lnet/minecraft/client/renderer/texture/TextureManager;)V"))
	private void ffml$finish(GameConfig config, CallbackInfo info) {
		ClientLifecycle.finish();
	}
}
