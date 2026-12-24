package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.ToggleKeyMapping;
import net.minecraftforge.client.settings.KeyConflictContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sneaking and sprinting, which toggle or are held by an option: a press set while a screen is open takes and reads as
 * down, as it does in the game.
 */
@Mixin(ToggleKeyMapping.class)
abstract class ToggleKeyMappingMixin extends KeyMapping {
	private ToggleKeyMappingMixin(String name, int code, String category) {
		super(name, code, category);
	}

	@ModifyExpressionValue(method = "setDown", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/ToggleKeyMapping;isConflictContextAndModifierActive()Z"))
	private boolean ffml$setOnPurpose(boolean active) {
		KeyMapping key = (KeyMapping) (Object) this;
		return active || key.getKeyConflictContext() == KeyConflictContext.IN_GAME
				&& key.getKeyModifier().isActive(key.getKeyConflictContext());
	}

	/** Forge's version for these keys does not ask the one of every key, where a key set on purpose reads as down. */
	@ModifyReturnValue(method = "isDown", at = @At("RETURN"))
	private boolean ffml$heldOnPurpose(boolean down) {
		return down || super.isDown();
	}
}
