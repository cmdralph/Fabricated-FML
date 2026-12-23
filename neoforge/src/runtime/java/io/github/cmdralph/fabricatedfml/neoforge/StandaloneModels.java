package io.github.cmdralph.fabricatedfml.neoforge;

import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelDiscovery;
import net.neoforged.neoforge.client.model.standalone.StandaloneModelLoader;

/**
 * What a resource reload hands from one step to the next for NeoForge's standalone models, where the game's own reload
 * runs. One reload runs at a time, and its steps follow each other.
 */
public final class StandaloneModels {
	private static volatile StandaloneModelLoader.LoadedModels loaded = StandaloneModelLoader.LoadedModels.EMPTY;
	private static volatile ModelBakery bakery;

	private StandaloneModels() {
	}

	/** Asks mods for their standalone models and has what they depend on read with the game's. */
	public static void discover(ModelDiscovery discovery) {
		loaded = StandaloneModelLoader.load(Runnable::run).join();
		loaded.models().values().forEach(discovery::addRoot);
	}

	/** The models the next bakery bakes beside the game's. */
	public static StandaloneModelLoader.LoadedModels baking(ModelBakery next) {
		bakery = next;
		return loaded;
	}

	/** The bakery of the last reload. */
	public static ModelBakery bakery() {
		return bakery;
	}
}
