package io.github.cmdralph.fabricatedfml.forge.network;

import java.util.ArrayList;
import java.util.List;

import io.github.cmdralph.fabricatedfml.forge.mixin.network.MappedRegistryAccess;
import it.unimi.dsi.fastutil.objects.ObjectList;
import net.fabricmc.fabric.api.event.registry.RegistryAttribute;
import net.fabricmc.fabric.api.event.registry.RegistryAttributeHolder;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * Numbers Forge's own entries after those of all mods, in the registries that Fabric API syncs. Then a client without
 * Forge numbers what it has as the server does ({@link OtherClients#registries}).
 */
public final class RegistryOrder {
	private RegistryOrder() {
	}

	/** Once every mod has registered and before anything goes by the numbers: while the registries are still open. */
	public static void arrange() {
		for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
			if (registry instanceof MappedRegistry<?> mapped
					&& RegistryAttributeHolder.get(registry.key()).hasAttribute(RegistryAttribute.SYNCED)) {
				moveToEnd(mapped);
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static <T> void moveToEnd(MappedRegistry<T> registry) {
		MappedRegistryAccess<T> access = (MappedRegistryAccess<T>) (Object) registry;
		ObjectList<Holder.Reference<T>> byNumber = access.ffml$byId();
		List<Holder.Reference<T>> ordered = new ArrayList<>(byNumber.size());
		List<Holder.Reference<T>> forges = new ArrayList<>();
		for (Holder.Reference<T> entry : byNumber) {
			(entry != null && OtherClients.isForges(entry.key().location()) ? forges : ordered).add(entry);
		}
		if (forges.isEmpty()) return;
		ordered.addAll(forges);
		for (int number = 0; number < ordered.size(); number++) {
			Holder.Reference<T> entry = ordered.get(number);
			byNumber.set(number, entry);
			if (entry != null) access.ffml$toId().put(entry.value(), number);
		}
		// The game keeps the entries in their order once it has been asked for them.
		access.ffml$holdersInOrder(null);
	}
}
