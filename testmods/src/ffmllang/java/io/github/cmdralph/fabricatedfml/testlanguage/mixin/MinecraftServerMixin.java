package io.github.cmdralph.fabricatedfml.testlanguage.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A library's mixin, which only the manifest of its jar tells of. */
@Mixin(targets = "net.minecraft.server.MinecraftServer")
abstract class MinecraftServerMixin {
	@Inject(method = "runServer", at = @At("HEAD"))
	private void ffmllang$run(CallbackInfo info) {
		System.setProperty("ffmllang.mixin", "applied");
	}
}
