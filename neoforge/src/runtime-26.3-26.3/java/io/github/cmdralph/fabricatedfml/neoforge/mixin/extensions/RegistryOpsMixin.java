package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ExtraCodecs;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(RegistryOps.class)
abstract class RegistryOpsMixin {
	/** The registry itself, which may be asked only after everything is loaded. */
	public static <E> MapCodec<HolderLookup.RegistryLookup<E>> retrieveRegistryLookup(ResourceKey<? extends Registry<? extends E>> key) {
		return ExtraCodecs.retrieveContext(ops -> {
			if (!(ops instanceof RegistryOps<?> registryOps)) return DataResult.error(() -> "Not a registry ops");
			if (registryOps.lookupProvider.<E>fullLookup(key).orElse(null) instanceof HolderLookup.RegistryLookup<E> registry) {
				return DataResult.success(registry, registry.registryLifecycle());
			}
			return DataResult.error(() -> "Unknown registry: " + key);
		});
	}
}
