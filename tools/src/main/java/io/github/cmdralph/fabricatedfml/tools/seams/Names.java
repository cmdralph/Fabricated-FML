package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Readable ids for seams that stay the same between versions. */
final class Names {
	/** Packages that hold unrelated things, so that what lies directly in them is a seam of its own. */
	private static final Set<String> BROAD = Set.of("common", "client", "server");
	/** The nested classes of an event that are one thing to implement with it. */
	private static final Set<String> PHASES = Set.of("Pre", "Post");

	private final Vocabulary vocabulary;
	private final Map<String, Integer> simpleNames = new HashMap<>();

	/** @param platform the platform's classes, among which a simple name should be one class */
	Names(Vocabulary vocabulary, Set<String> platform) {
		this.vocabulary = vocabulary;
		for (String name : platform) simpleNames.merge(simple(name), 1, Integer::sum);
	}

	/** {@code Outer.Inner}, or the whole name where two classes would read the same. */
	String readable(String type) {
		if (simpleNames.getOrDefault(simple(type), 0) <= 1) return simple(type);
		return type.startsWith(vocabulary.platform()) ? type.substring(vocabulary.platform().length()) : type;
	}

	private static String simple(String type) {
		return type.substring(type.lastIndexOf('/') + 1).replace('$', '.');
	}

	/** The outer event for a phase of it, else the class itself. */
	static String eventRoot(String event) {
		int dollar = event.lastIndexOf('$');
		return dollar > 0 && PHASES.contains(event.substring(dollar + 1)) ? event.substring(0, dollar) : event;
	}

	/**
	 * The feature an API class belongs to: its package, the whole of it below a broad one, or the class itself where it
	 * lies directly in a broad one.
	 */
	String api(String type, String member) {
		String path = vocabulary.inApi(type) ? type.substring(vocabulary.api().length()) : type;
		String[] parts = path.split("/");
		boolean broad = BROAD.contains(parts[0]);
		if (parts.length == 1 || broad && parts.length == 2) {
			int dollar = type.indexOf('$');
			String outer = readable(member == null && dollar >= 0 ? type.substring(0, dollar) : type);
			String folder = parts.length == 1 ? "" : parts[0] + "/";
			return "api:" + folder + outer + (member == null ? "" : "." + member);
		}
		return "api:" + (broad ? String.join("/", Arrays.copyOf(parts, parts.length - 1)) : parts[0]);
	}
}
