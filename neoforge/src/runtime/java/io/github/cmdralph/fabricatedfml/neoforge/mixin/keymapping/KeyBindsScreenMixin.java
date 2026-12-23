package io.github.cmdralph.fabricatedfml.neoforge.mixin.keymapping;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** A key is bound with the modifier that is held; a modifier alone once it is let go. */
@Mixin(KeyBindsScreen.class)
abstract class KeyBindsScreenMixin extends OptionsSubScreen {
	@Shadow
	public @Nullable KeyMapping selectedKey;

	/** A modifier that waits for the key it belongs to. */
	@Unique
	private InputConstants.@Nullable Key ffml$held;
	@Unique
	private boolean ffml$alone;

	private KeyBindsScreenMixin(Screen last, Options options, Component title) {
		super(last, options, title);
	}

	@WrapMethod(method = "keyPressed")
	private boolean ffml$press(KeyEvent event, Operation<Boolean> original) {
		InputConstants.Key key = InputConstants.getKey(event);
		// A key that is held comes again and again.
		if (selectedKey != null && !ffml$alone && KeyModifier.isKeyCodeModifier(key) && (ffml$held == null || ffml$held.equals(key))) {
			ffml$held = key;
			return true;
		}
		boolean taken = original.call(event);
		ffml$held = null;
		return taken;
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		if (!InputConstants.getKey(event).equals(ffml$held)) return super.keyReleased(event);
		ffml$held = null;
		if (selectedKey == null) return super.keyReleased(event);
		ffml$alone = true;
		try {
			return keyPressed(event);
		} finally {
			ffml$alone = false;
		}
	}

	@WrapOperation(method = "keyPressed", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;setKey(Lcom/mojang/blaze3d/platform/InputConstants$Key;)V"))
	private void ffml$bind(KeyMapping mapping, InputConstants.Key key, Operation<Void> original) {
		boolean combined = ffml$held != null && key != InputConstants.UNKNOWN;
		mapping.setKeyModifierAndCode(combined ? KeyModifier.getKeyModifier(ffml$held) : KeyModifier.NONE, key);
		original.call(mapping, key);
	}

	@WrapOperation(method = "lambda$addFooter$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;setKey(Lcom/mojang/blaze3d/platform/InputConstants$Key;)V"))
	private void ffml$reset(KeyMapping mapping, InputConstants.Key key, Operation<Void> original) {
		mapping.setToDefault();
		original.call(mapping, key);
	}
}
