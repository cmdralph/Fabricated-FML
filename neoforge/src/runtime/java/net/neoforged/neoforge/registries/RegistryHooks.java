package net.neoforged.neoforge.registries;

/** In NeoForge's package for what isn't open outside it. */
public final class RegistryHooks {
	private RegistryHooks() {
	}

	public static void unfreeze(BaseMappedRegistry<?> registry, boolean clearTags) {
		registry.unfreeze(clearTags);
	}
}
