package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import io.github.cmdralph.fabricatedfml.neoforge.Lifecycle;
import net.minecraft.server.Main;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fabric's registry API freezes the registries at the same call; the lower priority puts this before it. */
@Mixin(value = Main.class, priority = 500)
abstract class MainMixin {
	@Inject(method = "main", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;startTimerHackThread()V"))
	private static void ffml$beforeFreeze(String[] args, CallbackInfo info) {
		Lifecycle.beforeFreeze();
	}

	@Inject(method = "main", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;startTimerHackThread()V", shift = At.Shift.AFTER))
	private static void ffml$finish(String[] args, CallbackInfo info) {
		Lifecycle.finishServer();
	}
}
