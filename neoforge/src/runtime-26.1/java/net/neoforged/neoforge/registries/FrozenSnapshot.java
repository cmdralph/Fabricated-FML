package net.neoforged.neoforge.registries;

/** In NeoForge's package for what isn't open outside it. */
public final class FrozenSnapshot {
	private FrozenSnapshot() {
	}

	/** What NeoForge goes back to when a mod can't register; it reports that mod's error only if it has this. */
	public static void before() {
		GameData.vanillaSnapshot();
	}

	/** Again, now that Fabric's mods have registered too and the ids are final. */
	public static void take() {
		RegistryManager.takeFrozenSnapshot();
	}
}
