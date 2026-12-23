package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars.Found;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars.Selection;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery.Library;

/**
 * The libraries that jars bundle, and which copy of each is used beside some mods. That is asked at every step of settling
 * them, and comparing many versions takes long, so what was chosen among the same copies is remembered.
 */
final class BundledLibraries {
	private final Map<String, List<Found<Library>>> copies = new TreeMap<>();
	/** By library and the mods that bring a copy of it. */
	private final Map<String, Map<Set<Candidate>, Selection<Library>>> chosen = new HashMap<>();

	void add(Collection<Found<Library>> found) {
		for (Found<Library> copy : found) copies.computeIfAbsent(copy.jar().library(), name -> new ArrayList<>()).add(copy);
		chosen.clear();
	}

	void removeIf(Predicate<Found<Library>> unusable) {
		copies.values().forEach(some -> some.removeIf(unusable));
		chosen.clear();
	}

	Stream<Found<Library>> all() {
		return copies.values().stream().flatMap(List::stream);
	}

	/** The mods that bring a copy of one of these libraries. */
	Set<Candidate> bringing(Set<String> libraries) {
		return copies.entrySet().stream().filter(library -> libraries.contains(library.getKey())).flatMap(library -> library.getValue().stream())
				.map(copy -> copy.handle().parent()).filter(Objects::nonNull).collect(Collectors.toSet());
	}

	Selection<Library> choose(Set<Candidate> mods) {
		return choose(mods, copies.keySet());
	}

	/** Of each of these libraries the copy to use among those that these mods bring, or jars that are no mods. */
	Selection<Library> choose(Set<Candidate> mods, Set<String> libraries) {
		List<Found<Library>> used = new ArrayList<>();
		List<NestedJars.Unmet<Library>> unmet = new ArrayList<>();
		copies.forEach((library, some) -> {
			if (!libraries.contains(library)) return;
			Set<Candidate> parents = new HashSet<>();
			for (Found<Library> copy : some) {
				Candidate parent = copy.handle().parent();
				if (parent != null && mods.contains(parent)) parents.add(parent);
			}
			Selection<Library> one = chosen.computeIfAbsent(library, name -> new HashMap<>()).computeIfAbsent(parents, there -> NestedJars.select(
					some.stream().filter(copy -> copy.handle().parent() == null || there.contains(copy.handle().parent())).toList()));
			used.addAll(one.chosen());
			unmet.addAll(one.unmet());
		});
		return new Selection<>(used, unmet);
	}
}
