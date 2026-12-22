package net.neoforged.neoforge.registries;

import net.minecraft.resources.ResourceKey;

/** In NeoForge's package for what isn't open outside it. */
public final class RegistryHooks {
	private RegistryHooks() {
	}

	public static void unfreeze(BaseMappedRegistry<?> registry, boolean clearTags) {
		registry.unfreeze(clearTags);
	}

	/** Tells the callbacks a mod gave its registry about a new entry. */
	public static <T> void added(BaseMappedRegistry<T> registry, ResourceKey<T> key, T value) {
		if (!registry.addCallbacks.isEmpty()) {
			int id = registry.getId(value);
			registry.addCallbacks.forEach(callback -> callback.onAdd(registry, id, key, value));
		}
	}

	/** Tells them the registry is complete. */
	public static <T> void baked(BaseMappedRegistry<T> registry) {
		registry.bakeCallbacks.forEach(callback -> callback.onBake(registry));
	}
}
