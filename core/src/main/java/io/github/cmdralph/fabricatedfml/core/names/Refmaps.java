package io.github.cmdralph.fabricatedfml.core.names;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * A mixin refmap: for each mixin class, what the strings written in it stand for. The strings are the keys and stay; what
 * they stand for gets the game's names, in {@code mappings} and in each section of {@code data}.
 */
final class Refmaps {
	private static final int MAX_LENGTH = 16 << 20;

	private Refmaps() {
	}

	private static Map<String, Object> parse(byte[] json) throws JsonException {
		return Json.parseObject(new String(json, StandardCharsets.UTF_8), MAX_LENGTH);
	}

	/** Adds the {@code mappings} of a refmap to {@code into}, by the internal name of the mixin class. */
	static void read(byte[] json, Map<String, Map<String, String>> into) throws JsonException {
		classes(parse(json).get("mappings")).forEach((type, references) ->
				into.computeIfAbsent(type.replace('.', '/'), name -> new LinkedHashMap<>()).putAll(references));
	}

	/** The refmap with the game's names, or {@code json} itself where none of it changes. */
	static byte[] rename(byte[] json, Selectors selectors) throws JsonException {
		Map<String, Object> root = parse(json);
		boolean[] isChanged = new boolean[1];
		Map<String, Object> renamed = new LinkedHashMap<>();
		renamed.put("mappings", renamed(classes(root.get("mappings")), selectors, isChanged));
		if (root.get("data") instanceof Map<?, ?> data) {
			Map<String, Object> sections = new LinkedHashMap<>();
			data.forEach((section, classes) -> sections.put((String) section, renamed(classes(classes), selectors, isChanged)));
			renamed.put("data", sections);
		}
		return isChanged[0] ? Json.write(renamed, false).getBytes(StandardCharsets.UTF_8) : json;
	}

	/** What Mixin reads of a section: a text for each reference of each class. */
	private static Map<String, Map<String, String>> classes(Object section) {
		Map<String, Map<String, String>> classes = new LinkedHashMap<>();
		if (!(section instanceof Map<?, ?> map)) return classes;
		map.forEach((type, references) -> {
			if (!(references instanceof Map<?, ?> entries)) return;
			Map<String, String> texts = new LinkedHashMap<>();
			entries.forEach((reference, value) -> {
				if (value instanceof String text) texts.put((String) reference, text);
			});
			classes.put((String) type, texts);
		});
		return classes;
	}

	private static Map<String, Map<String, String>> renamed(Map<String, Map<String, String>> classes, Selectors selectors, boolean[] isChanged) {
		classes.forEach((type, references) -> {
			String self = type.replace('.', '/');
			references.replaceAll((reference, value) -> {
				// A refmap can list thousands of long selectors for one class.
				Fence.check();
				String renamed = selectors.rename(value, Selectors.Kind.EITHER, self, null);
				isChanged[0] |= !renamed.equals(value);
				return renamed;
			});
		});
		return classes;
	}
}
