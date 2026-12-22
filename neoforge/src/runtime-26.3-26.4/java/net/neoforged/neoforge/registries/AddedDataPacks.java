package net.neoforged.neoforge.registries;

import net.fabricmc.fabric.api.event.registry.DynamicRegistries;

import io.github.cmdralph.fabricatedfml.neoforge.DataPacks;

/** In NeoForge's package because what a mod says about its registry isn't open outside it. */
public final class AddedDataPacks {
	private AddedDataPacks() {
	}

	public static void world(Record data) {
		world((NewDatapackRegistryEvent.RegistryData<?>) data);
	}

	private static <T> void world(NewDatapackRegistryEvent.RegistryData<T> data) {
		DataPacks.add(data.loaderData(), data.networkCodec());
	}

	public static void reloadable(Record data) {
		reloadable((NewDatapackRegistryEvent.RegistryData<?>) data);
	}

	private static <T> void reloadable(NewDatapackRegistryEvent.RegistryData<T> data) {
		DataPacks.remember(data.loaderData());
		DynamicRegistries.registerReloadable(data.loaderData().key(), data.loaderData().elementCodec());
	}
}
