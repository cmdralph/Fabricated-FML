package io.github.cmdralph.fabricatedfml.probe;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagLoader;

/**
 * Fabric API fills the common tags as NeoForge does, and in places with more, which then is in each tag of a mod's that
 * takes a common one in. On Fabric that is right, and NeoForge has nothing to compare it with. It counts only as far as it
 * would be there too with Fabric API's tags below those of all mods, where NeoForge has its own: what a mod takes out of a
 * tag has to stay out.
 */
final class FabricTags {
	private static final String PACK = "fabric-convention-tags-v2";

	private final Map<Identifier, List<Identifier>> with;
	private final Map<Identifier, List<Identifier>> without;

	private FabricTags(Map<Identifier, List<Identifier>> with, Map<Identifier, List<Identifier>> without) {
		this.with = with;
		this.without = without;
	}

	static <T> FabricTags of(ResourceManager resources, HolderLookup.RegistryLookup<T> lookup) {
		Map<Boolean, List<PackResources>> packs = resources.listPacks().collect(Collectors.partitioningBy(pack -> pack.packId().equals(PACK)));
		if (packs.get(true).isEmpty()) return new FabricTags(Map.of(), Map.of());
		Set<Identifier> known = lookup.listElementIds().map(ResourceKey::identifier).collect(Collectors.toSet());
		TagLoader<Identifier> loader = new TagLoader<>((id, required) -> Optional.of(id).filter(known::contains), Registries.tagsDirPath(lookup.key()));
		List<PackResources> lowest = Stream.concat(packs.get(true).stream(), packs.get(false).stream()).toList();
		return new FabricTags(tags(loader, lowest), tags(loader, packs.get(false)));
	}

	/** To close the manager would close the packs, which the server goes on using. */
	private static Map<Identifier, List<Identifier>> tags(TagLoader<Identifier> loader, List<PackResources> packs) {
		return loader.build(loader.load(new MultiPackResourceManager(PackType.SERVER_DATA, packs)));
	}

	/** What a tag has only because Fabric API put it there or into a tag that this one takes in. */
	Set<Identifier> addedTo(Identifier tag) {
		Set<Identifier> added = new HashSet<>(with.getOrDefault(tag, List.of()));
		without.getOrDefault(tag, List.of()).forEach(added::remove);
		return added;
	}

	/** What a data map with these keys has only because Fabric API put it into a tag that is one of them. */
	Set<Identifier> addedThrough(Set<String> keys) {
		Set<Identifier> added = new HashSet<>();
		Set<Identifier> meant = new HashSet<>();
		for (String key : keys) {
			if (key.startsWith("#")) {
				Identifier tag = Identifier.parse(key.substring(1));
				added.addAll(addedTo(tag));
				meant.addAll(without.getOrDefault(tag, List.of()));
			} else {
				meant.add(Identifier.parse(key));
			}
		}
		added.removeAll(meant);
		return added;
	}
}
