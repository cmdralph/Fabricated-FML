package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.ToggleKeyMapping;
import net.minecraftforge.client.settings.KeyConflictContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A key that toggles, such as sneaking with that option, takes a press set while a screen is open, as it does in the game. */
@Mixin(ToggleKeyMapping.class)
abstract class ToggleKeyMappingMixin {
	@ModifyExpressionValue(method = "setDown", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/ToggleKeyMapping;isConflictContextAndModifierActive()Z"))
	private boolean ffml$setOnPurpose(boolean active) {
		KeyMapping key = (KeyMapping) (Object) this;
		return active || key.getKeyConflictContext() == KeyConflictContext.IN_GAME
				&& key.getKeyModifier().isActive(key.getKeyConflictContext());
	}
}
