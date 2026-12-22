package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.Map;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.MappedRegistry;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.RegistryLoadTask;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import io.github.cmdralph.fabricatedfml.neoforge.DataPacks;
import io.github.cmdralph.fabricatedfml.neoforge.SkippedEntry;

@Mixin(RegistryLoadTask.class)
abstract class RegistryLoadTaskMixin<T> {
	@WrapOperation(method = "<init>", at = @At(value = "NEW", target = "net/minecraft/core/MappedRegistry"))
	private MappedRegistry<T> ffml$registry(ResourceKey<?> key, Lifecycle lifecycle, Operation<MappedRegistry<T>> original,
			@Local(argsOnly = true) RegistryDataLoader.RegistryData<T> data) {
		MappedRegistry<T> registry = DataPacks.create(data);
		return registry != null ? registry : original.call(key, lifecycle);
	}

	/** An entry that was left out on purpose is no error. */
	@WrapOperation(method = "/^lambda\\$registerElements\\$/", at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	private Object ffml$skip(Map<?, ?> errors, Object key, Object error, Operation<Object> original) {
		return error == SkippedEntry.INSTANCE ? null : original.call(errors, key, error);
	}
}
