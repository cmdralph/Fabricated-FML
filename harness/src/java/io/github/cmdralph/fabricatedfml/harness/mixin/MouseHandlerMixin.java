package io.github.cmdralph.fabricatedfml.harness.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A test client leaves the mouse to whoever is using the computer. */
@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
	@Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true)
	private void harness$leaveMouse(CallbackInfo info) {
		info.cancel();
	}
}
