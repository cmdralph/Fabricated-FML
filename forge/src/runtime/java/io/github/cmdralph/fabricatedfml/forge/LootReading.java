package io.github.cmdralph.fabricatedfml.forge;

import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The data that the loot files being read on this thread come from. Forge passes it along to say of a table whether it is the
 * game's own; the game's methods, which stay for Fabric API, don't.
 */
public final class LootReading {
	private static final ThreadLocal<ResourceManager> RESOURCES = new ThreadLocal<>();

	private LootReading() {
	}

	public static void start(ResourceManager resources) {
		RESOURCES.set(resources);
	}

	public static void stop() {
		RESOURCES.remove();
	}

	public static ResourceManager resources() {
		ResourceManager resources = RESOURCES.get();
		return resources != null ? resources : ResourceManager.Empty.INSTANCE;
	}
}
