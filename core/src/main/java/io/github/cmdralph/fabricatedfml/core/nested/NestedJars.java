package io.github.cmdralph.fabricatedfml.core.nested;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.Versions;

/** Jar-in-jar: reads a jar's list of bundled jars and picks one copy of each library. */
public final class NestedJars {
	public static final String METADATA_PATH = "META-INF/jarjar/metadata.json";
	/** The list of 1024 jars with the longest names is under this. */
	public static final int MAX_LENGTH = 1 << 20;
	private static final int MAX_JARS = 1024;
	private static final int MAX_TEXT = 256;
	private static final int MAX_PATH = 512;
	/** Distinct versions times distinct ranges of one library; past it the copies are refused instead of compared. */
	private static final long MAX_COMPARISONS = 100_000;
	/** How many different versions and ranges of one library a jar and all it bundles may ask for. */
	private static final int MAX_WISHES = 16;
	/** What a jar's say in the version of a library counts, shared among its ranges: any number of these divides it. */
	private static final long VOTE = 720_720;

	private record Wish(String owner, String range) {
	}

	/**
	 * A bundled jar that was found.
	 *
	 * @param source what the player sees, e.g. {@code example-1.0.jar > library.jar}
	 * @param owner  the jar in the mods folder that brings it
	 * @param handle the caller's own: where the jar is, or which jar bundles it
	 */
	public record Found<T>(NestedJar jar, String source, String owner, T handle) {
	}

	/** A copy whose range the chosen version of its library misses, so the jar bundling it can't load. */
	public record Unmet<T>(Found<T> request, String reason) {
	}

	/** {@code chosen} holds at most one copy of each {@code group:artifact}, in that order. */
	public record Selection<T>(List<Found<T>> chosen, List<Unmet<T>> unmet) {
		public Selection {
			chosen = List.copyOf(chosen);
			unmet = List.copyOf(unmet);
		}
	}

	private NestedJars() {
	}

	public static List<NestedJar> parse(String json) throws MetadataException {
		Map<String, Object> root;
		try {
			root = Json.parseObject(json);
		} catch (JsonException e) {
			throw new MetadataException("its list of bundled jars can't be read: " + e.getMessage(), e);
		}
		Object jars = root.get("jars");
		if (jars == null) return List.of();
		if (!(jars instanceof List<?> list)) throw broken("'jars' is no list");
		if (list.size() > MAX_JARS) throw broken("it names more than " + MAX_JARS + " jars");
		List<NestedJar> parsed = new ArrayList<>(list.size());
		for (Object entry : list) parsed.add(jar(entry));
		return parsed;
	}

	/**
	 * Of all found copies of each {@code group:artifact}, the one to use: the highest version inside every range, or, when
	 * the ranges don't overlap, the version most of them hold. As in FML, the range of a single copy isn't checked.
	 */
	public static <T> Selection<T> select(List<Found<T>> found) {
		Map<String, List<Found<T>>> libraries = new TreeMap<>();
		for (Found<T> one : found) {
			libraries.computeIfAbsent(one.jar().group() + ":" + one.jar().artifact(), name -> new ArrayList<>()).add(one);
		}
		List<Found<T>> chosen = new ArrayList<>();
		List<Unmet<T>> unmet = new ArrayList<>();
		libraries.forEach((name, copies) -> {
			copies.sort(Comparator.<Found<T>, String>comparing(Found::source)
					.thenComparing(c -> c.jar().path())
					.thenComparing(c -> c.jar().range()));
			if (copies.size() == 1) chosen.add(copies.get(0));
			else choose(name, copies, chosen, unmet);
		});
		return new Selection<>(chosen, unmet);
	}

	private static <T> void choose(String name, List<Found<T>> all, List<Found<T>> chosen, List<Unmet<T>> unmet) {
		Map<String, Long> wishes = all.stream().map(c -> List.of(c.owner(), c.jar().version(), c.jar().range())).distinct()
				.collect(Collectors.groupingBy(wish -> wish.get(0), Collectors.counting()));
		List<Found<T>> copies = new ArrayList<>();
		for (Found<T> copy : all) {
			if (wishes.get(copy.owner()) <= MAX_WISHES) copies.add(copy);
			else unmet.add(new Unmet<>(copy, copy.owner() + " bundles too many different versions of " + name));
		}
		// Each jar has one vote, or listing a library again and again would decide for all others.
		List<Wish> asked = copies.stream().map(c -> new Wish(c.owner(), c.jar().range())).distinct().toList();
		Map<String, Long> owners = asked.stream().collect(Collectors.groupingBy(Wish::owner, Collectors.counting()));
		Map<String, Long> ranges = asked.stream().collect(Collectors.groupingBy(Wish::range, TreeMap::new,
				Collectors.summingLong(wish -> VOTE / owners.get(wish.owner()))));
		List<String> versions = copies.stream().map(c -> c.jar().version()).distinct().toList();
		if ((long) versions.size() * ranges.size() > MAX_COMPARISONS) {
			copies.forEach(c -> unmet.add(new Unmet<>(c, "too many different versions of " + name + " are bundled")));
			return;
		}
		String best = null;
		long most = 0;
		for (String version : versions) {
			long held = 0;
			for (Map.Entry<String, Long> range : ranges.entrySet()) {
				if (holds(range.getKey(), version)) held += range.getValue();
			}
			// Maven's comparison is no order for odd versions, so they can't be sorted by it first.
			if (held > most || held == most && best != null && Versions.compare(version, best) > 0) {
				best = version;
				most = held;
			}
		}
		for (Found<T> copy : copies) {
			if (best != null && copy.jar().version().equals(best)) {
				chosen.add(copy);
				break;
			}
		}
		for (Found<T> copy : copies) {
			if (best != null && holds(copy.jar().range(), best)) continue;
			String wanted = copy.source() + " asks for " + name + " " + describe(copy.jar().range());
			unmet.add(new Unmet<>(copy, best == null ? wanted + ", and no bundled copy fits"
					: wanted + ", but other mods need version " + best));
		}
	}

	private static boolean holds(String range, String version) {
		try {
			return Versions.matches(range, version);
		} catch (MetadataException e) {
			return false;
		}
	}

	private static String describe(String range) {
		return range.length() > MAX_TEXT ? "in a range that is too long" : Versions.describe(range);
	}

	private static NestedJar jar(Object entry) throws MetadataException {
		Map<?, ?> jar = object(entry, "a jar");
		Map<?, ?> identifier = object(jar.get("identifier"), "identifier");
		Map<?, ?> version = object(jar.get("version"), "version");
		String range = text(version, "range", MAX_TEXT);
		String artifactVersion = required(version, "artifactVersion", MAX_TEXT);
		Versions.matches(range, artifactVersion);
		String path = required(jar, "path", MAX_PATH);
		if (!inside(path)) throw broken("the path '" + path + "' doesn't stay inside the jar");
		if (identifier.get("group") == null) throw broken("an entry has no group");
		// It may be empty: Kotlin for Forge lists two like that.
		return new NestedJar(text(identifier, "group", MAX_TEXT), required(identifier, "artifact", MAX_TEXT), range,
				artifactVersion, path);
	}

	/** A plain relative entry name: no root, drive, backslash, or empty, {@code .} or {@code ..} part. */
	private static boolean inside(String path) {
		if (path.indexOf('\\') >= 0 || path.indexOf(':') >= 0) return false;
		for (String part : path.split("/", -1)) {
			if (part.isEmpty() || part.equals(".") || part.equals("..")) return false;
		}
		return true;
	}

	private static Map<?, ?> object(Object value, String what) throws MetadataException {
		if (value instanceof Map<?, ?> map) return map;
		throw broken(what + " is missing or no object");
	}

	private static String required(Map<?, ?> map, String key, int max) throws MetadataException {
		String value = text(map, key, max);
		if (value.isEmpty()) throw broken("an entry has no " + key);
		return value;
	}

	private static String text(Map<?, ?> map, String key, int max) throws MetadataException {
		Object value = map.get(key);
		if (value == null) return "";
		if (!(value instanceof String text)) throw broken("'" + key + "' is no text");
		if (text.length() > max) throw broken("'" + key + "' is too long");
		if (text.chars().anyMatch(Character::isISOControl)) throw broken("'" + key + "' holds control characters");
		return text;
	}

	private static MetadataException broken(String problem) {
		return new MetadataException("its list of bundled jars is broken: " + problem);
	}
}
