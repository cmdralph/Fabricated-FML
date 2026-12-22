package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.resources.RegistryDataLoader.RegistryData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.neoforge.registries.RegistryBuilder;

/** The registries mods fill from data packs. Fabric API keeps the list of them, so mods of both kinds see all. */
public final class DataPacks {
	private static final Map<ResourceKey<?>, RegistryData<?>> ADDED = new ConcurrentHashMap<>();
	private static final Map<ResourceManager, List<Registry.PendingTags<?>>> TAGS = new WeakHashMap<>();

	private DataPacks() {
	}

	/** @param network null when clients aren't told of the entries */
	public static <T> void add(RegistryData<T> data, Codec<T> network) {
		ADDED.put(data.key(), data);
		if (network == null) DynamicRegistries.register(data.key(), data.elementCodec());
		else DynamicRegistries.registerSynced(data.key(), data.elementCodec(), network);
	}

	/** Keeps what the mod said about a registry that was added in another way. */
	public static void remember(RegistryData<?> data) {
		ADDED.put(data.key(), data);
	}

	/** The same registries, each as the mod described it: Fabric API keeps the codecs only. */
	public static List<RegistryData<?>> described(List<RegistryData<?>> registries) {
		if (registries.stream().noneMatch(data -> ADDED.containsKey(data.key()))) return registries;
		return registries.stream().<RegistryData<?>>map(data -> ADDED.getOrDefault(data.key(), data)).toList();
	}

	/** Null for a registry that isn't one of a NeoForge mod. */
	@SuppressWarnings("unchecked")
	public static <T> MappedRegistry<T> create(RegistryData<T> data) {
		if (ADDED.get(data.key()) != data) return null;
		RegistryBuilder<T> builder = new RegistryBuilder<>(data.key());
		data.registryBuilderConsumer().accept(builder);
		return (MappedRegistry<T>) builder.disableRegistrationCheck().create();
	}

	/** Load conditions may ask for tags that are read but not in force yet. */
	public static void tags(ResourceManager resources, List<Registry.PendingTags<?>> tags) {
		synchronized (TAGS) {
			TAGS.put(resources, List.copyOf(tags));
		}
	}

	public static List<Registry.PendingTags<?>> tags(ResourceManager resources) {
		synchronized (TAGS) {
			return TAGS.getOrDefault(resources, List.of());
		}
	}
}
