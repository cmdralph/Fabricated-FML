package io.github.cmdralph.fabricatedfml.testmod.mixin;

import io.github.cmdralph.fabricatedfml.testmod.KeyCheck;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The game asks the system which keys are held, so a check can't hold one without this. */
@Mixin(Screen.class)
abstract class ScreenMixin {
	@Inject(method = "hasControlDown", at = @At("HEAD"), cancellable = true)
	private static void ffmltest$control(CallbackInfoReturnable<Boolean> result) {
		if (KeyCheck.holdsControl()) {
			result.setReturnValue(true);
		}
	}
}
