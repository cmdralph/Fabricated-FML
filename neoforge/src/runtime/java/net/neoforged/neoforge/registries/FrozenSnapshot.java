package net.neoforged.neoforge.registries;

/** In NeoForge's package for a method that is private to it. */
public final class FrozenSnapshot {
	private FrozenSnapshot() {
	}

	/** Again, now that Fabric's mods have registered too and the ids are final. */
	public static void take() {
		RegistryManager.takeFrozenSnapshot();
	}
}
