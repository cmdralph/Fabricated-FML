package io.github.cmdralph.fabricatedfml.tools;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One difference between a vanilla class and the platform's.
 *
 * @param key     the class, or the class, {@code #} and the member ({@code name(args)ret} or {@code name:desc}); what a
 *                later step attaches to, such as the seam that covers it
 * @param vanilla what vanilla has, where the kind has a before and an after, else null
 * @param patched what the platform has, likewise
 * @param hooks   for changed code, the calls it makes into the platform
 */
record Change(String key, Kind kind, String vanilla, String patched, List<String> hooks) {
	enum Kind {
		CLASS_ADDED, CLASS_REMOVED, SUPERCLASS, INTERFACE_ADDED, INTERFACE_REMOVED, CLASS_ACCESS, FIELD_ADDED, FIELD_REMOVED,
		FIELD_ACCESS, METHOD_ADDED, METHOD_REMOVED, METHOD_ACCESS, METHOD_CODE,
		/** Code that differs only because it was compiled again: the platform has no patch for the source file. */
		METHOD_RECOMPILED;

		String label() {
			return name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
		}
	}

	Change {
		hooks = List.copyOf(hooks);
	}

	static Change of(String key, Kind kind) {
		return new Change(key, kind, null, null, List.of());
	}

	/** The internal name of the class the change is in. */
	String owner() {
		int hash = key.indexOf('#');
		return hash < 0 ? key : key.substring(0, hash);
	}

	Map<String, Object> json() {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("key", key);
		json.put("kind", kind.label());
		if (vanilla != null) json.put("vanilla", vanilla);
		if (patched != null) json.put("patched", patched);
		if (!hooks.isEmpty()) json.put("hooks", hooks);
		return json;
	}
}
