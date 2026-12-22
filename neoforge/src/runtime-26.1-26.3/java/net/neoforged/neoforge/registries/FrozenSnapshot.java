package net.neoforged.neoforge.registries;

import java.lang.reflect.Field;
import java.util.Map;

/** In NeoForge's package for what isn't open outside it. */
public final class FrozenSnapshot {
	private FrozenSnapshot() {
	}

	/**
	 * NeoForge puts the registries back as they were when a mod can't register, then ends the launch with that mod's error.
	 * Fabric's mods have registered here too, so there is no such state: with nothing to put back, only the error is left.
	 */
	public static void before() {
		try {
			Field snapshot = RegistryManager.class.getDeclaredField("vanillaSnapshot");
			snapshot.setAccessible(true);
			snapshot.set(null, Map.of());
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("NeoForge keeps its registries in another way than expected", e);
		}
	}

	/** Again, now that Fabric's mods have registered too and the ids are final. */
	public static void take() {
		RegistryManager.takeFrozenSnapshot();
	}
}
