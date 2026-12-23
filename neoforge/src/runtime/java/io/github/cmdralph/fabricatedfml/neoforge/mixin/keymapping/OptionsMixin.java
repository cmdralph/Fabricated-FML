package io.github.cmdralph.fabricatedfml.neoforge.mixin.keymapping;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Mods register their key mappings before the player's keys are read, which are kept with their modifiers. */
@Mixin(Options.class)
abstract class OptionsMixin {
	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;load()V"))
	private void ffml$register(CallbackInfo info) {
		ClientHooks.onRegisterKeyMappings((Options) (Object) this, CategoryAccess.ffml$sorted());
	}

	@WrapOperation(method = "processOptions", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;saveString()Ljava/lang/String;"))
	private String ffml$save(KeyMapping mapping, Operation<String> original) {
		String key = original.call(mapping);
		return mapping.getKeyModifier() == KeyModifier.NONE ? key : key + ":" + mapping.getKeyModifier();
	}

	@WrapOperation(method = "processOptions", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/InputConstants;getKey(Ljava/lang/String;)Lcom/mojang/blaze3d/platform/InputConstants$Key;"))
	private InputConstants.Key ffml$load(String saved, Operation<InputConstants.Key> original, @Share("modifier") LocalRef<KeyModifier> modifier) {
		String[] parts = saved.split(":", 2);
		modifier.set(parts.length == 1 ? KeyModifier.NONE : KeyModifier.valueFromString(parts[1]));
		return original.call(parts[0]);
	}

	@WrapOperation(method = "processOptions", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;setKey(Lcom/mojang/blaze3d/platform/InputConstants$Key;)V", ordinal = 0))
	private void ffml$set(KeyMapping mapping, InputConstants.Key key, Operation<Void> original, @Share("modifier") LocalRef<KeyModifier> modifier) {
		mapping.setKeyModifierAndCode(modifier.get(), key);
		original.call(mapping, key);
	}
}
