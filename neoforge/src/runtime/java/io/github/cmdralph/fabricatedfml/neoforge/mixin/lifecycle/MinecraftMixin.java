package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import io.github.cmdralph.fabricatedfml.neoforge.ClientLifecycle;
import io.github.cmdralph.fabricatedfml.neoforge.Lifecycle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfig;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** As {@link MainMixin}: Fabric freezes the registries at the same call. */
@Mixin(value = Minecraft.class, priority = 500)
abstract class MinecraftMixin {
	@Shadow
	@Final
	private ReloadableResourceManager resourceManager;

	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/lang/Thread;currentThread()Ljava/lang/Thread;"))
	private void ffml$beforeFreeze(GameConfig config, CallbackInfo info) {
		Lifecycle.beforeFreeze();
	}

	@Inject(method = "<init>", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/GameRenderer;registerPanoramaTextures(Lnet/minecraft/client/renderer/texture/TextureManager;)V"))
	private void ffml$finish(GameConfig config, CallbackInfo info) {
		ClientLifecycle.finish();
	}

	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;setAllowCursorChanges(Z)V"))
	private void ffml$clientHooks(GameConfig config, CallbackInfo info) {
		ClientHooks.initClientHooks((Minecraft) (Object) this, resourceManager);
	}
}
