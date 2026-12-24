package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.util.Map;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyMappingLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Key mappings with a modifier: a key reaches the mappings whose modifier is held and whose context is active. That holds
 * with any NeoForge mod, since the controls screen then lets the player give every mapping a modifier. NeoForge's table of
 * them has the name of the game's, which goes by the key alone and which Fabric mods may read, so both are there.
 */
@Mixin(value = KeyMapping.class, priority = 500)
abstract class KeyMappingLookupMixin {
	private static final KeyMappingLookup MAP = new KeyMappingLookup();

	/** While a key is let go: the mappings that it is the modifier of are let go too. Keys come on the render thread only. */
	@Unique
	private static boolean ffml$releasing;

	@Shadow
	private boolean isDown;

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
		return MAP.getAll((InputConstants.Key) key, ffml$releasing);
	}

	/**
	 * NeoForge reads a key of its own context for play as up while a screen is open. The game lets every key go when a screen
	 * opens, so one that is down then was set on purpose, as Fabric mods set the game's keys. A mod's context still counts.
	 */
	@ModifyReturnValue(method = "isDown", at = @At("RETURN"))
	private boolean ffml$setOnPurpose(boolean down) {
		if (down || !isDown) return down;
		KeyMapping key = (KeyMapping) (Object) this;
		return key.getKeyConflictContext() == KeyConflictContext.IN_GAME && key.getKeyModifier().isActive(key.getKeyConflictContext());
	}

	@Inject(method = "resetMapping", at = @At("HEAD"))
	private static void ffml$clear(CallbackInfo info) {
		MAP.clear();
	}

	@Inject(method = "registerMapping", at = @At("TAIL"))
	private void ffml$register(InputConstants.Key key, CallbackInfo info) {
		MAP.put(key, (KeyMapping) (Object) this);
	}
}
