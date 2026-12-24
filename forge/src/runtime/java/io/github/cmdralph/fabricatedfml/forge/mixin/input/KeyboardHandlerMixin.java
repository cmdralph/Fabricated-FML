package io.github.cmdralph.fabricatedfml.forge.mixin.input;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.client.ForgeHooksClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forge's events around a key, in the game's method, which Fabric API's screen events are injected into: theirs stay
 * around the game's calls, and Forge's run inside them.
 */
@Mixin(KeyboardHandler.class)
abstract class KeyboardHandlerMixin {
	@Inject(method = "keyPress", at = @At("TAIL"))
	private void ffml$keyInput(long window, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
		ForgeHooksClient.onKeyInput(key, scanCode, action, modifiers);
	}

	@WrapOperation(method = "lambda$keyPress$5",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;keyPressed(III)Z"))
	private static boolean ffml$keyPressed(Screen screen, int key, int scanCode, int modifiers, Operation<Boolean> original) {
		return ForgeHooksClient.onScreenKeyPressedPre(screen, key, scanCode, modifiers)
				|| original.call(screen, key, scanCode, modifiers)
				|| ForgeHooksClient.onScreenKeyPressedPost(screen, key, scanCode, modifiers);
	}

	@WrapOperation(method = "lambda$keyPress$5",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;keyReleased(III)Z"))
	private static boolean ffml$keyReleased(Screen screen, int key, int scanCode, int modifiers, Operation<Boolean> original) {
		return ForgeHooksClient.onScreenKeyReleasedPre(screen, key, scanCode, modifiers)
				|| original.call(screen, key, scanCode, modifiers)
				|| ForgeHooksClient.onScreenKeyReleasedPost(screen, key, scanCode, modifiers);
	}
}
