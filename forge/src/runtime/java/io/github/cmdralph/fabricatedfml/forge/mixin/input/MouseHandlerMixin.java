package io.github.cmdralph.fabricatedfml.forge.mixin.input;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.client.ForgeHooksClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forge's events around a mouse button, in the game's method, which Fabric API's screen events are injected into: theirs
 * stay around the game's calls, and Forge's run inside them.
 */
@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
	/** Before the game does anything with the button but note that it is held. */
	@Inject(method = "onPress", cancellable = true,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getOverlay()Lnet/minecraft/client/gui/screens/Overlay;", ordinal = 0))
	private void ffml$beforeButton(long window, int button, int action, int modifiers, CallbackInfo ci) {
		if (ForgeHooksClient.onMouseButtonPre(button, action, modifiers)) ci.cancel();
	}

	@Inject(method = "onPress", at = @At("TAIL"))
	private void ffml$afterButton(long window, int button, int action, int modifiers, CallbackInfo ci) {
		ForgeHooksClient.onMouseButtonPost(button, action, modifiers);
	}

	@WrapOperation(method = "lambda$onPress$0",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;mouseClicked(DDI)Z"))
	private static boolean ffml$clicked(Screen screen, double x, double y, int button, Operation<Boolean> original) {
		if (ForgeHooksClient.onScreenMouseClickedPre(screen, x, y, button)) return true;
		boolean handled = original.call(screen, x, y, button);
		return ForgeHooksClient.onScreenMouseClickedPost(screen, x, y, button, handled);
	}

	@WrapOperation(method = "lambda$onPress$1",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;mouseReleased(DDI)Z"))
	private static boolean ffml$released(Screen screen, double x, double y, int button, Operation<Boolean> original) {
		if (ForgeHooksClient.onScreenMouseReleasedPre(screen, x, y, button)) return true;
		boolean handled = original.call(screen, x, y, button);
		return ForgeHooksClient.onScreenMouseReleasedPost(screen, x, y, button, handled);
	}
}
