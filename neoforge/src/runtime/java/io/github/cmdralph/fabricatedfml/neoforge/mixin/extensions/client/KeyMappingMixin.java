package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Several mods may make key mappings at once while they load. */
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

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void ffml$forThreads(CallbackInfo info) {
		ALL = new ConcurrentHashMap<>(ALL);
		MAP = new ConcurrentHashMap<>(MAP);
	}

	@WrapOperation(method = "registerMapping", at = @At(value = "INVOKE", target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
	private Object ffml$listForThreads(Map<Object, Object> map, Object key, Function<Object, Object> list, Operation<Object> original) {
		return original.call(map, key, (Function<Object, Object>) one -> new CopyOnWriteArrayList<>((List<?>) list.apply(one)));
	}
}
