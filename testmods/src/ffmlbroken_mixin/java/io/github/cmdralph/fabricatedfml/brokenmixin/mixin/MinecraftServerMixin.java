package io.github.cmdralph.fabricatedfml.brokenmixin.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
	// MinecraftServer has no such method, so this required injector cannot apply.
	@Inject(method = "ffmlNoSuchMethod", at = @At("HEAD"))
	private void ffmlbroken$never(CallbackInfo info) {
		info.cancel();
	}
}
