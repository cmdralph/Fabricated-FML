package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.WritableRegistry;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.RegistryLoadTask;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import io.github.cmdralph.fabricatedfml.neoforge.FullLookup;

@Mixin(RegistryDataLoader.class)
abstract class RegistryLookupMixin {
	@ModifyReturnValue(method = "createContext", at = @At("RETURN"))
	private static RegistryOps.RegistryInfoLookup ffml$registries(RegistryOps.RegistryInfoLookup entries,
			@Local(argsOnly = true, ordinal = 0) List<HolderLookup.RegistryLookup<?>> loaded, @Local(argsOnly = true, ordinal = 1) List<RegistryLoadTask<?>> loading) {
		Map<ResourceKey<?>, HolderLookup<?>> registries = new HashMap<>();
		loaded.forEach(registry -> registries.put(registry.key(), registry));
		for (RegistryLoadTask<?> task : loading) {
			WritableRegistry<?> registry = ((RegistryLoadTaskAccessor) task).ffml$registry();
			registries.put(registry.key(), registry);
		}
		return new FullLookup(entries, registries);
	}
}
