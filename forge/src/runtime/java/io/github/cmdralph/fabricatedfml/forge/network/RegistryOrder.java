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
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Numbers what a client isn't sent after all else, in the registries that Fabric API syncs. Then such a client numbers
 * what it has as the server does ({@link OtherClients#registries}, {@link OtherClients#forForges}).
 */
public final class RegistryOrder {
	private static boolean potionsForForge;

	private RegistryOrder() {
	}

	/** Once every mod has registered and before anything goes by the numbers: while the registries are still open. */
	public static void arrange() {
		syncPotions();
		for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
			if (registry instanceof MappedRegistry<?> mapped
					&& RegistryAttributeHolder.get(registry.key()).hasAttribute(RegistryAttribute.SYNCED)) {
				moveToEnd(mapped);
			}
		}
	}

	/**
	 * Fabric API leaves potions numbered as each side registered them, but Forge's mods send them by number. Where one of
	 * them adds a potion, Fabric API syncs them as well, and turns away a client with Forge that lacks one of Forge's mods.
	 */
	private static void syncPotions() {
		RegistryAttributeHolder potions = RegistryAttributeHolder.get(BuiltInRegistries.POTION.key());
		if (potions.hasAttribute(RegistryAttribute.SYNCED)) return;
		if (ForgeRegistries.POTIONS.getKeys().stream().noneMatch(OtherClients::isForgesOrItsMods)) return;
		potions.addAttribute(RegistryAttribute.SYNCED);
		potionsForForge = true;
	}

	/** Whether potions are synced for Forge's mods alone, which a client without Forge doesn't have. */
	static boolean syncsPotionsForForge() {
		return potionsForForge;
	}

	@SuppressWarnings("unchecked")
	private static <T> void moveToEnd(MappedRegistry<T> registry) {
		MappedRegistryAccess<T> access = (MappedRegistryAccess<T>) (Object) registry;
		ObjectList<Holder.Reference<T>> byNumber = access.ffml$byId();
		List<Holder.Reference<T>> ordered = new ArrayList<>(byNumber.size());
		ResourceLocation name = registry.key().location();
		for (Holder.Reference<T> entry : byNumber) {
			if (entry == null || !OtherClients.isSentLast(name, entry.key().location())) ordered.add(entry);
		}
		if (ordered.size() == byNumber.size()) return;
		// Fabric API's client numbers what it isn't sent in the order of the registry's names, which is not the order of
		// registration: the same order here gives the same numbers.
		for (ResourceLocation id : registry.keySet()) {
			if (OtherClients.isSentLast(name, id)) ordered.add(registry.getHolderOrThrow(ResourceKey.create(registry.key(), id)));
		}
		for (int number = 0; number < ordered.size(); number++) {
			Holder.Reference<T> entry = ordered.get(number);
			byNumber.set(number, entry);
			if (entry != null) access.ffml$toId().put(entry.value(), number);
		}
		// The game keeps the entries in their order once it has been asked for them.
		access.ffml$holdersInOrder(null);
	}
}
