package io.github.cmdralph.fabricatedfml.neoforge.mixin.keymapping;

import java.util.Map;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricatedfml.neoforge.KeyMappings;

/** A key reaches the mappings whose modifier is held and whose context is active. */
@Mixin(KeyMapping.class)
abstract class KeyMappingMixin {
	/** While a key is let go: the mappings that it is the modifier of are let go too. Keys come on the render thread only. */
	@Unique
	private static boolean ffml$releasing;

	@Shadow
	protected InputConstants.Key key;

	@WrapMethod(method = "set")
	private static void ffml$set(InputConstants.Key key, boolean down, Operation<Void> original) {
		ffml$releasing = !down;
		try {
			original.call(key, down);
		} finally {
			ffml$releasing = false;
		}
	}

	@WrapOperation(method = "forAllKeyMappings", at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"))
	private static Object ffml$byModifier(Map<?, ?> map, Object key, Operation<Object> original) {
		return KeyMappings.LOOKUP.getAll((InputConstants.Key) key, ffml$releasing);
	}

	@Inject(method = "resetMapping", at = @At("HEAD"))
	private static void ffml$clear(CallbackInfo info) {
		KeyMappings.LOOKUP.clear();
	}

	@Inject(method = "registerMapping", at = @At("TAIL"))
	private void ffml$register(InputConstants.Key key, CallbackInfo info) {
		KeyMappings.LOOKUP.put(key, ffml$self());
	}

	@ModifyReturnValue(method = "isDown", at = @At("RETURN"))
	private boolean ffml$isActive(boolean down) {
		return down && (ffml$self().isConflictContextAndModifierActive() || this instanceof ToggleKeyMappingAccess toggle && toggle.ffml$needsToggle().getAsBoolean());
	}

	@ModifyReturnValue(method = "same", at = @At("RETURN"))
	private boolean ffml$conflicts(boolean sameKey, KeyMapping other) {
		KeyMapping self = ffml$self();
		IKeyConflictContext context = self.getKeyConflictContext();
		if (!context.conflicts(other.getKeyConflictContext()) && !other.getKeyConflictContext().conflicts(context)) return sameKey;
		KeyModifier modifier = self.getKeyModifier();
		KeyModifier otherModifier = other.getKeyModifier();
		if (modifier.matches(other.getKey()) || otherModifier.matches(key)) return true;
		// In the game a held modifier doesn't keep a key without one from working: E still opens the inventory while sneaking.
		return sameKey && (modifier == otherModifier
				|| context.conflicts(KeyConflictContext.IN_GAME) && (modifier == KeyModifier.NONE || otherModifier == KeyModifier.NONE));
	}

	@ModifyReturnValue(method = "getTranslatedKeyMessage", at = @At("RETURN"))
	private Component ffml$withModifier(Component name) {
		return ffml$self().getKeyModifier().getCombinedName(key, () -> name);
	}

	@ModifyReturnValue(method = "isDefault", at = @At("RETURN"))
	private boolean ffml$isDefaultModifier(boolean defaultKey) {
		return defaultKey && ffml$self().getKeyModifier() == ffml$self().getDefaultKeyModifier();
	}

	@Unique
	private KeyMapping ffml$self() {
		return (KeyMapping) (Object) this;
	}
}
