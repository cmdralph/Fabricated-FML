package io.github.cmdralph.fabricatedfml.core.mixin;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/** A refmap: for each mixin class, what the references written in it stand for. */
final class Refmap {
	static final Refmap NONE = new Refmap(Map.of());
	private static final int MAX_LENGTH = 16 << 20;
	/** For one reference: real ones reach 493. */
	private static final int MAX_REFERENCE = 8192;

	private final Map<String, Map<?, ?>> mappings;

	private Refmap(Map<String, Map<?, ?>> mappings) {
		this.mappings = mappings;
	}

	static Refmap parse(byte[] json) throws JsonException {
		Object value = Json.parseObject(new String(json, StandardCharsets.UTF_8), MAX_LENGTH).get("mappings");
		if (!(value instanceof Map<?, ?> classes)) return NONE;
		Map<String, Map<?, ?>> mappings = new HashMap<>();
		classes.forEach((name, references) -> {
			if (!(references instanceof Map<?, ?> map)) return;
			for (Object reference : map.values()) {
				if (reference instanceof String text && text.length() > MAX_REFERENCE) throw new IllegalArgumentException("a reference is too long");
			}
			mappings.put(String.valueOf(name).replace('.', '/'), map);
		});
		return new Refmap(mappings);
	}

	/** Several as one; of two that say something of one reference, the first counts. */
	static Refmap all(List<Refmap> refmaps) {
		Map<String, Map<Object, Object>> all = new HashMap<>();
		for (Refmap one : refmaps) {
			one.mappings.forEach((mixin, references) -> {
				Map<Object, Object> known = all.computeIfAbsent(mixin, name -> new HashMap<>());
				references.forEach(known::putIfAbsent);
			});
		}
		return new Refmap(new HashMap<>(all));
	}

	/** What {@code reference}, written in {@code mixin} (internal name), stands for. */
	String resolve(String mixin, String reference) {
		Map<?, ?> references = mappings.get(mixin);
		if (references == null) return reference;
		Object mapped = references.get(reference);
		// An annotation can list one long string a hundred thousand times, and no key is that long.
		if (mapped == null && reference.length() <= MAX_REFERENCE) mapped = references.get(reference.replaceAll("\\s", ""));
		return mapped instanceof String string ? string : reference;
	}
}
