package io.github.cmdralph.fabricatedfml.forge.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.settings.IKeyConflictContext;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.settings.KeyMappingLookup;
import net.minecraftforge.client.settings.KeyModifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;

/**
 * Key mappings with a modifier and a context: a key reaches the mappings whose modifier is held and whose context is
 * active. Forge's table of them has the name of the game's, which goes by the key alone and which Fabric mods may read, so
 * both are there: the game keeps its own up to date, and Forge's decides what a key does.
 */
@Mixin(value = KeyMapping.class, priority = 500)
abstract class KeyMappingMixin {
	/** Forge's table keeps what it holds in static fields, so that this and the one in Forge's added field are one. */
	@Unique
	private static final KeyMappingLookup ffml$lookup = new KeyMappingLookup();

	@Shadow
	@Final
	private static Map<String, KeyMapping> ALL;

	@Shadow
	@Final
	@Mutable
	private static Map<InputConstants.Key, KeyMapping> MAP;

	@Shadow
	private boolean isDown;

	@Shadow
	private int clickCount;

	@Shadow(remap = false)
	private KeyModifier keyModifierDefault;

	@Shadow(remap = false)
	private KeyModifier keyModifier;

	@Shadow(remap = false)
	private IKeyConflictContext keyConflictContext;

	/** The static initializer is Forge's, which fills its own field and leaves the game's empty. */
	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$gameTable(CallbackInfo ci) {
		if (MAP == null) MAP = new HashMap<>();
	}

	/** The game's constructor, which Forge's fields have to be filled behind. */
	@Inject(method = "<init>(Ljava/lang/String;Lcom/mojang/blaze3d/platform/InputConstants$Type;ILjava/lang/String;)V", at = @At("TAIL"))
	private void ffml$forgeFields(String name, InputConstants.Type type, int code, String category, CallbackInfo ci) {
		keyModifierDefault = KeyModifier.NONE;
		keyModifier = KeyModifier.NONE;
		keyConflictContext = KeyConflictContext.UNIVERSAL;
		ffml$lookup.put(type.getOrCreate(code), (KeyMapping) (Object) this);
	}

	/** Returning nothing for the game's one mapping, so that it does no more with the key itself. */
	@WrapOperation(method = "set", at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"))
	private static Object ffml$holdAll(Map<?, ?> game, Object key, Operation<Object> original, InputConstants.Key pressed, boolean down) {
		for (KeyMapping mapping : ffml$lookup.getAll(pressed)) mapping.setDown(down);
		return null;
	}

	@WrapOperation(method = "click", at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"))
	private static Object ffml$clickAll(Map<?, ?> game, Object key, Operation<Object> original, InputConstants.Key pressed) {
		for (KeyMapping mapping : ffml$lookup.getAll(pressed)) ((KeyMappingMixin) (Object) mapping).clickCount++;
		return null;
	}

	/**
	 * Forge reads a key of its own context for play as up while a screen is open. The game lets every key go when a screen
	 * opens, so one that is down then was set on purpose, as Fabric mods set the game's keys. A mod's context still counts.
	 */
	@ModifyReturnValue(method = "isDown", at = @At("RETURN"))
	private boolean ffml$setOnPurpose(boolean down) {
		return down || isDown && keyConflictContext == KeyConflictContext.IN_GAME && keyModifier.isActive(keyConflictContext);
	}

	@Inject(method = "resetMapping", at = @At("HEAD"))
	private static void ffml$rebuild(CallbackInfo ci) {
		ffml$lookup.clear();
		for (KeyMapping mapping : ALL.values()) ffml$lookup.put(mapping.getKey(), mapping);
	}
}
