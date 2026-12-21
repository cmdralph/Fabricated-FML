package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(IntegratedServer.class)
abstract class IntegratedServerMixin {
	@Inject(method = "initServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/server/IntegratedServer;loadLevel()V"))
	private void ffml$aboutToStart(CallbackInfoReturnable<Boolean> info) {
		ServerLifecycleHooks.handleServerAboutToStart((MinecraftServer) (Object) this);
	}

	@Inject(method = "initServer", at = @At("TAIL"))
	private void ffml$starting(CallbackInfoReturnable<Boolean> info) {
		ServerLifecycleHooks.handleServerStarting((MinecraftServer) (Object) this);
	}
}
