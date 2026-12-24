package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.ToggleKeyMapping;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sneaking, sprinting, attacking and using, which toggle or are held by an option: a press set while a screen is open takes
 * and reads as down, as it does in the game.
 */
@Mixin(ToggleKeyMapping.class)
abstract class ToggleKeyMappingMixin extends KeyMapping {
	private ToggleKeyMappingMixin(String name, int code, KeyMapping.Category category) {
		super(name, code, category);
	}

	@ModifyExpressionValue(method = "setDown", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/ToggleKeyMapping;isConflictContextAndModifierActive()Z"))
	private boolean ffml$setOnPurpose(boolean active) {
		return active || getKeyConflictContext() == KeyConflictContext.IN_GAME && getKeyModifier().isActive(getKeyConflictContext());
	}

	/** NeoForge's version for these keys does not ask the one of every key, where a key set on purpose reads as down. */
	@ModifyReturnValue(method = "isDown", at = @At("RETURN"))
	private boolean ffml$heldOnPurpose(boolean down) {
		return down || super.isDown();
	}
}
