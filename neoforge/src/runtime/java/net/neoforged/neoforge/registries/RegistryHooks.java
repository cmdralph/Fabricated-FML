package net.neoforged.neoforge.registries;

/** In NeoForge's package for what isn't open outside it. */
public final class RegistryHooks {
	private RegistryHooks() {
	}

	/** Again, now that Fabric's mods have registered too and the ids are final. */
	public static void takeFrozenSnapshot() {
		RegistryManager.takeFrozenSnapshot();
	}

	public static void unfreeze(BaseMappedRegistry<?> registry, boolean clearTags) {
		registry.unfreeze(clearTags);
	}
}
