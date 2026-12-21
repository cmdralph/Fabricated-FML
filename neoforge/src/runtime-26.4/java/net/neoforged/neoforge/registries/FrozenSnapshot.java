package net.neoforged.neoforge.registries;

import java.lang.reflect.Method;

/** For what NeoForge keeps private. */
public final class FrozenSnapshot {
	private FrozenSnapshot() {
	}

	/** This version keeps nothing to go back to when a mod can't register. */
	public static void before() {
	}

	/** Again, now that Fabric's mods have registered too and the ids are final. */
	public static void take() {
		try {
			Method snapshot = RegistryManager.class.getDeclaredMethod("snapshotSyncedRegistries");
			snapshot.setAccessible(true);
			snapshot.invoke(null);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("NeoForge can't record the ids of the registries", e);
		}
	}
}
