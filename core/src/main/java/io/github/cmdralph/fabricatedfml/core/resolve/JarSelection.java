package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.maven.artifact.versioning.ArtifactVersion;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.InvalidVersionSpecificationException;
import org.apache.maven.artifact.versioning.Restriction;
import org.apache.maven.artifact.versioning.VersionRange;

import io.github.cmdralph.fabricatedfml.core.metadata.Dialect;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;

/**
 * Which of the bundled jars FML's locator adds to its list, and in what order: JarJar's selector. Nothing but the order of
 * hash containers decides that order, so the same containers are filled here, in the same way and with keys that hash the
 * same. Which jars are used is decided elsewhere ({@code NestedJars}).
 *
 * <p>Jars of one hash, which a jar can make at will, cost no more than the logarithm of their number each, as all keys can
 * be compared.
 */
final class JarSelection {
	/** How many different ranges one library is asked for in; a few in real packs. */
	private static final int MAX_RANGES = 64;
	/** The parts of the range that these leave; real ones leave one. Each version is compared with each part. */
	private static final int MAX_PARTS = 16;

	/** A library. */
	private record Library(String group, String artifact) implements Comparable<Library> {
		@Override
		public int hashCode() {
			return Objects.hash(group, artifact);
		}

		@Override
		public int compareTo(Library other) {
			int byGroup = group.compareTo(other.group);
			return byGroup != 0 ? byGroup : artifact.compareTo(other.artifact);
		}
	}

	/** One entry of a list of bundled jars: equal and hashed as JarJar's metadata is. */
	static final class Key implements Comparable<Key> {
		private final Library library;
		private final VersionRange range;
		private final ArtifactVersion version;
		/** The range, written one way. */
		private final String wanted;
		/** All that two equal entries share, in one order. */
		private final String text;
		private final int hash;

		Key(NestedJar jar) {
			library = new Library(jar.group(), jar.artifact());
			try {
				range = VersionRange.createFromVersionSpec(jar.range());
			} catch (InvalidVersionSpecificationException e) {
				throw new IllegalArgumentException("'" + jar.range() + "' is no version range", e);
			}
			version = new DefaultArtifactVersion(jar.version());
			hash = Objects.hash(library, Objects.hash(range, version), jar.path(), jar.obfuscated());
			// No part holds a control character.
			StringBuilder parts = new StringBuilder(canonical(range.getRecommendedVersion()));
			for (Restriction part : range.getRestrictions()) {
				parts.append('\0').append(canonical(part.getLowerBound())).append('\0').append(part.isLowerBoundInclusive())
						.append('\0').append(canonical(part.getUpperBound())).append('\0').append(part.isUpperBoundInclusive());
			}
			wanted = parts.toString();
			text = String.join("\0", jar.group(), jar.artifact(), jar.path(), String.valueOf(jar.obfuscated()), canonical(version), wanted);
		}

		private static String canonical(ArtifactVersion version) {
			return version == null ? "" : new ComparableVersion(version.toString()).getCanonical();
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Key key && hash == key.hash && text.equals(key.text);
		}

		@Override
		public int hashCode() {
			return hash;
		}

		@Override
		public int compareTo(Key other) {
			return text.compareTo(other.text);
		}
	}

	/** What the selector made of one library: it keeps these in a hash set, whose order is the one it goes through them in. */
	private static final class Result implements Comparable<Result> {
		private final Library library;
		private final Key chosen;
		private final int hash;

		Result(Library library, Set<Key> entries, Key chosen) {
			this.library = library;
			this.chosen = chosen;
			// As Objects.hash of the library, the set of its entries and the optional choice.
			hash = Objects.hash(library, entries.stream().mapToInt(Key::hashCode).sum(), chosen == null ? 0 : chosen.hashCode());
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Result result && library.equals(result.library);
		}

		@Override
		public int hashCode() {
			return hash;
		}

		@Override
		public int compareTo(Result other) {
			return library.compareTo(other.library);
		}
	}

	private JarSelection() {
	}

	/**
	 * The bundled jars that FML adds, in its order. Where it takes one of several alike by chance, the first one here is taken.
	 *
	 * @param files the jars in its list so far, in a fixed order
	 */
	static List<JarTree> select(List<JarTree> files, Dialect dialect) {
		Map<Key, JarTree> found = new HashMap<>(dialect.multimapCapacity());
		Deque<JarTree> open = new ArrayDeque<>(files);
		while (!open.isEmpty()) {
			for (JarTree.Bundled one : open.remove().bundled()) {
				found.putIfAbsent(one.key(), one.jar());
				open.add(one.jar());
			}
		}
		// Sizes and ways of adding are those of guava's HashMultimap.
		Map<Library, Set<Key>> libraries = new HashMap<>(dialect.multimapCapacity());
		for (Key key : found.keySet()) {
			Set<Key> entries = libraries.get(key.library);
			if (entries == null) libraries.put(key.library, entries = new HashSet<>(3));
			entries.add(key);
		}
		Set<Result> results = new HashSet<>();
		libraries.forEach((library, entries) -> results.add(new Result(library, entries, choose(entries))));
		Map<String, JarTree> added = new HashMap<>();
		for (Result result : results) {
			if (result.chosen == null) continue;
			JarTree jar = found.get(result.chosen);
			added.merge(jar.identification(), jar, (first, second) -> first);
		}
		files.forEach(file -> added.remove(file.identification()));
		return List.copyOf(added.values());
	}

	/** The entry to take of one library; null where FML finds none, and then doesn't start. */
	private static Key choose(Set<Key> entries) {
		if (entries.size() <= 1) return entries.iterator().next();
		VersionRange range = null;
		Set<String> ranges = new HashSet<>();
		for (Key entry : entries) {
			// What is asked for again leaves the same.
			if (!ranges.add(entry.wanted)) continue;
			range = range == null ? entry.range : range.restrict(entry.range);
			if (ranges.size() > MAX_RANGES || range.getRestrictions().size() > MAX_PARTS) return null;
		}
		if (range.getRecommendedVersion() != null || !range.hasRestrictions()) return null;
		for (Key entry : entries) {
			if (range.containsVersion(entry.version)) return entry;
		}
		return null;
	}
}
