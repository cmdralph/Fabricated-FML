package io.github.cmdralph.fabricatedfml.neoforge.mixin.keymapping;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(KeyBindsList.KeyEntry.class)
abstract class KeyEntryMixin {
	@WrapOperation(method = "lambda$new$2", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;setKey(Lcom/mojang/blaze3d/platform/InputConstants$Key;)V"))
	private static void ffml$reset(KeyMapping mapping, InputConstants.Key key, Operation<Void> original) {
		mapping.setToDefault();
		original.call(mapping, key);
	}
}
