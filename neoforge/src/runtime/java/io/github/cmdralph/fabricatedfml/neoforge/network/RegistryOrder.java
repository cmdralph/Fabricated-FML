package io.github.cmdralph.fabricatedfml.neoforge.network;

import java.util.ArrayList;
import java.util.List;

import io.github.cmdralph.fabricatedfml.neoforge.mixin.network.MappedRegistryAccess;
import it.unimi.dsi.fastutil.objects.ObjectList;
import net.fabricmc.fabric.api.event.registry.RegistryAttribute;
import net.fabricmc.fabric.api.event.registry.RegistryAttributeHolder;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/**
 * Numbers what a client without NeoForge isn't sent after all else, in the registries that Fabric API syncs. Then such a
 * client numbers what it has as the server does ({@link OtherClients#registries}).
 */
public final class RegistryOrder {
	private RegistryOrder() {
	}

	/** Once every mod has registered and before anything goes by the numbers: while the registries are still open. */
	public static void neoForgeLast() {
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
		List<Holder.Reference<T>> neoForges = new ArrayList<>();
		Identifier name = registry.key().identifier();
		for (Holder.Reference<T> entry : byNumber) {
			(OtherClients.isLeftOut(name, entry.key().identifier()) ? neoForges : ordered).add(entry);
		}
		if (neoForges.isEmpty()) return;
		ordered.addAll(neoForges);
		for (int number = 0; number < ordered.size(); number++) {
			byNumber.set(number, ordered.get(number));
			access.ffml$toId().put(ordered.get(number).value(), number);
		}
	}
}
