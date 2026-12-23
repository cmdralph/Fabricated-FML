package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.Map;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.resources.RegistryLoadTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import io.github.cmdralph.fabricatedfml.neoforge.SkippedEntry;

@Mixin(RegistryLoadTask.class)
abstract class RegistryLoadTaskMixin {
	/** An entry that was left out on purpose is no error. */
	@WrapOperation(method = "/^lambda\\$registerElements\\$/", at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	private Object ffml$skip(Map<?, ?> errors, Object key, Object error, Operation<Object> original) {
		return error == SkippedEntry.INSTANCE ? null : original.call(errors, key, error);
	}
}
