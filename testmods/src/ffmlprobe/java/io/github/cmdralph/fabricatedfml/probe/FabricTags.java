package io.github.cmdralph.fabricatedfml.probe;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagLoader;

/**
 * Fabric API fills the common tags as NeoForge does, and in places with more, which then is in each tag of a mod's that
 * takes a common one in. On Fabric that is right, and NeoForge has nothing to compare it with.
 */
final class FabricTags {
	private static final String PACK = "fabric-convention-tags-v2";

	private final Map<Identifier, List<Identifier>> all;
	private final Map<Identifier, List<Identifier>> others;

	private FabricTags(Map<Identifier, List<Identifier>> all, Map<Identifier, List<Identifier>> others) {
		this.all = all;
		this.others = others;
	}

	static <T> FabricTags of(ResourceManager resources, HolderLookup.RegistryLookup<T> lookup) {
		Set<Identifier> known = lookup.listElementIds().map(ResourceKey::identifier).collect(Collectors.toSet());
		TagLoader<Identifier> loader = new TagLoader<>((id, required) -> Optional.of(id).filter(known::contains), Registries.tagsDirPath(lookup.key()));
		Map<Identifier, List<TagLoader.EntryWithSource>> files = loader.load(resources);
		if (files.values().stream().flatMap(List::stream).noneMatch(entry -> entry.source().equals(PACK))) return new FabricTags(Map.of(), Map.of());
		Map<Identifier, List<TagLoader.EntryWithSource>> without = new HashMap<>();
		files.forEach((tag, entries) -> without.put(tag, entries.stream().filter(entry -> !entry.source().equals(PACK)).toList()));
		return new FabricTags(loader.build(files), loader.build(without));
	}

	/** What a tag has only because Fabric API put it there or into a tag that this one takes in. */
	Set<Identifier> addedTo(Identifier tag) {
		Set<Identifier> added = new HashSet<>(all.getOrDefault(tag, List.of()));
		others.getOrDefault(tag, List.of()).forEach(added::remove);
		return added;
	}
}
