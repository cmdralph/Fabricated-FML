package io.github.cmdralph.fabricatedfml.neoforge.mixin.keymapping;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.ToggleKeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ToggleKeyMapping.class)
abstract class ToggleKeyMappingMixin {
	/** The first call is the one that switches it. */
	@WrapWithCondition(method = "setDown", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;setDown(Z)V", ordinal = 0))
	private boolean ffml$whereActive(KeyMapping mapping, boolean down) {
		return mapping.isConflictContextAndModifierActive();
	}
}
