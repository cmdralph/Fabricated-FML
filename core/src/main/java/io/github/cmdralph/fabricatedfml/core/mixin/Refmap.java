package io.github.cmdralph.fabricatedfml.core.mixin;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/** A refmap: for each mixin class, what the references written in it stand for. */
final class Refmap {
	static final Refmap NONE = new Refmap(Map.of());
	private static final int MAX_LENGTH = 16 << 20;

	private final Map<String, Map<?, ?>> mappings;

	private Refmap(Map<String, Map<?, ?>> mappings) {
		this.mappings = mappings;
	}

	static Refmap parse(byte[] json) throws JsonException {
		Object value = Json.parseObject(new String(json, StandardCharsets.UTF_8), MAX_LENGTH).get("mappings");
		if (!(value instanceof Map<?, ?> classes)) return NONE;
		Map<String, Map<?, ?>> mappings = new HashMap<>();
		classes.forEach((name, references) -> {
			if (references instanceof Map<?, ?> map) mappings.put(String.valueOf(name).replace('.', '/'), map);
		});
		return new Refmap(mappings);
	}

	/** What {@code reference}, written in {@code mixin} (internal name), stands for. */
	String resolve(String mixin, String reference) {
		Map<?, ?> references = mappings.get(mixin);
		if (references == null) return reference;
		Object mapped = references.get(reference);
		if (mapped == null) mapped = references.get(reference.replaceAll("\\s", ""));
		return mapped instanceof String string ? string : reference;
	}
}
