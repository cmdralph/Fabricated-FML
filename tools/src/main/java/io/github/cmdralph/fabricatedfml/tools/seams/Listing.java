package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The methods the build has recipes for, as {@code listing.json} names them.
 *
 * @param methods sorted by class, then by method
 */
record Listing(List<Method> methods) {
	/** Larger than any listing: the file is the build's own. */
	private static final int MAX_LENGTH = 1 << 26;

	enum Kind {
		/** The game has it, and the recipe changes it. */
		CHANGED,
		/** The recipe adds it in the place of one the class inherits from the game, so the game runs it. */
		OVERRIDES,
		/** The recipe adds it, and the game never calls it by itself. */
		ADDED
	}

	/**
	 * @param method   as {@code name(args)ret}
	 * @param required it gives an added field its value or calls a new superclass's constructor, so it is always there
	 */
	record Method(String owner, String method, Kind kind, boolean required) implements Comparable<Method> {
		String at() {
			return owner + "#" + method;
		}

		@Override
		public int compareTo(Method other) {
			return at().compareTo(other.at());
		}
	}

	Listing {
		methods = methods.stream().sorted().toList();
	}

	Listing with(Set<Method> more) {
		return more.isEmpty() ? this : new Listing(Stream.concat(methods.stream(), more.stream()).toList());
	}

	static Listing parse(String text) throws JsonException {
		if (!(Json.parseObject(text, MAX_LENGTH).get("classes") instanceof List<?> classes)) {
			throw new JsonException("The listing has no classes");
		}
		List<Method> methods = new ArrayList<>();
		for (Object one : classes) {
			if (!(one instanceof Map<?, ?> entry) || !(entry.get("class") instanceof String owner)
					|| !(entry.get("methods") instanceof List<?> listed)) {
				throw new JsonException("A class of the listing has no name or no methods");
			}
			for (Object each : listed) {
				if (!(each instanceof Map<?, ?> method) || !(method.get("method") instanceof String signature)) {
					throw new JsonException("A method of " + owner + " has no name");
				}
				methods.add(new Method(owner, signature, kind(method.get("kind"), owner + "#" + signature), Boolean.TRUE.equals(method.get("required"))));
			}
		}
		return new Listing(methods);
	}

	private static Kind kind(Object kind, String at) throws JsonException {
		for (Kind one : Kind.values()) {
			if (one.name().toLowerCase(java.util.Locale.ROOT).equals(kind)) return one;
		}
		throw new JsonException(at + " is of an unknown kind: " + kind);
	}
}
