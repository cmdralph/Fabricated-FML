package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.Map;
import java.util.Optional;

import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;

/** Gives the registries themselves beside the ways to get single entries of them. */
public record FullLookup(RegistryOps.RegistryInfoLookup entries, Map<ResourceKey<?>, HolderLookup<?>> registries) implements RegistryOps.RegistryInfoLookup {
	@Override
	public <T> Optional<HolderGetter<T>> lookup(ResourceKey<? extends Registry<? extends T>> key) {
		return entries.lookup(key);
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T> Optional<HolderLookup<T>> fullLookup(ResourceKey<? extends Registry<? extends T>> key) {
		return Optional.ofNullable((HolderLookup<T>) registries.get(key));
	}
}
