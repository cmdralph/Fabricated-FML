package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;

/** How reasons and warnings name a mod: its display name with the id, or the id alone. */
final class Names {
	private static final int MAX_LENGTH = 100;

	private final Map<String, String> display = new HashMap<>();

	static Names of(List<Candidate> candidates) {
		Names names = new Names();
		for (Candidate candidate : candidates) {
			for (Mod mod : candidate.file().mods()) names.display.putIfAbsent(mod.id(), mod.name());
		}
		return names;
	}

	String label(String id) {
		String name = display.get(id);
		return name == null || name.equals(id) ? shorten(id) : shorten(name) + " (" + shorten(id) + ")";
	}

	static String shorten(String text) {
		return text.length() <= MAX_LENGTH ? text : text.substring(0, MAX_LENGTH) + "...";
	}
}
