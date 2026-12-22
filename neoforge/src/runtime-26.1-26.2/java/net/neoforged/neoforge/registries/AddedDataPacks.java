package net.neoforged.neoforge.registries;

import io.github.cmdralph.fabricatedfml.neoforge.DataPacks;

/** In this package for the record that NeoForge keeps to it. */
public final class AddedDataPacks {
	private AddedDataPacks() {
	}

	public static void add(Record data) {
		add((DataPackRegistryEvent.DataPackRegistryData<?>) data);
	}

	private static <T> void add(DataPackRegistryEvent.DataPackRegistryData<T> data) {
		DataPacks.add(data.loaderData(), data.networkCodec());
	}
}
