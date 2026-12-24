package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.metadata.VersionMemory;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars.Found;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars.Selection;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.translate.Discovery.Library;

/**
 * The libraries that jars bundle, and which copy of each is used beside some mods. That is asked at every step of settling
 * them, and comparing many versions takes long, so what came of that is remembered. What was chosen isn't: there can be as
 * many choices as mods, each with a reason for every copy that doesn't fit.
 */
final class BundledLibraries {
	private final Map<String, List<Found<Library>>> copies = new TreeMap<>();
	private final VersionMemory memory;

	BundledLibraries(VersionMemory memory) {
		this.memory = memory;
	}

	void add(Collection<Found<Library>> found) {
		for (Found<Library> copy : found) copies.computeIfAbsent(copy.jar().library(), name -> new ArrayList<>()).add(copy);
	}

	/** Goes on with other jars in place of these, as {@code copy} gives them. */
	void replace(UnaryOperator<Found<Library>> copy) {
		copies.values().forEach(some -> some.replaceAll(copy));
	}

	void removeIf(Predicate<Found<Library>> unusable) {
		copies.values().forEach(some -> some.removeIf(unusable));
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
		return NestedJars.select(copies.entrySet().stream().filter(library -> libraries.contains(library.getKey())).flatMap(library -> library.getValue().stream())
				.filter(copy -> copy.handle().parent() == null || mods.contains(copy.handle().parent())).toList(), memory);
	}
}
