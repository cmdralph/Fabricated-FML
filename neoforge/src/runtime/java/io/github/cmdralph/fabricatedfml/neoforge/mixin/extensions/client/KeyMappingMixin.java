package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.github.cmdralph.fabricatedfml.neoforge.KeyMappings;

/**
 * Key mappings with a modifier, which several mods may make at once while they load. A key reaches the mappings whose
 * modifier is held and whose context is active. That holds with any NeoForge mod, since the controls screen then lets the
 * player give every mapping a modifier.
 */
@Mixin(value = KeyMapping.class, priority = 500)
abstract class KeyMappingMixin {
	@Shadow
	@Final
	@Mutable
	private static Map<String, KeyMapping> ALL;
	@Shadow
	@Final
	@Mutable
	private static Map<InputConstants.Key, List<KeyMapping>> MAP;

	@Shadow
	protected InputConstants.Key key;

	/** While a key is let go: the mappings that it is the modifier of are let go too. Keys come on the render thread only. */
	@Unique
	private static boolean ffml$releasing;

	public void setKeyModifierAndCode(KeyModifier modifier, InputConstants.Key key) {
		KeyMapping self = (KeyMapping) (Object) this;
		KeyMappings.LOOKUP.remove(self);
		this.key = key;
		self.keyModifier = modifier.matches(key) ? KeyModifier.NONE : modifier;
		KeyMappings.LOOKUP.put(key, self);
	}

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$forThreads(CallbackInfo info) {
		ALL = new ConcurrentHashMap<>(ALL);
		MAP = new ConcurrentHashMap<>(MAP);
	}

	@WrapOperation(method = "registerMapping", at = @At(value = "INVOKE", target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
	private Object ffml$listForThreads(Map<Object, Object> map, Object key, Function<Object, Object> list, Operation<Object> original) {
		return original.call(map, key, (Function<Object, Object>) one -> new CopyOnWriteArrayList<>((List<?>) list.apply(one)));
	}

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
		KeyMappings.LOOKUP.put(key, (KeyMapping) (Object) this);
	}
}
