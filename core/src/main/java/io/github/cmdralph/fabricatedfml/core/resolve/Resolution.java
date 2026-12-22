package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which jars load and which don't.
 *
 * @param loaded   in load order, dependencies first
 * @param replaced the jars that another with the same mod takes the place of, with that one, whether it loads or not
 */
public record Resolution(List<Candidate> loaded, List<Rejection> disabled, Map<Candidate, Candidate> replaced, List<String> warnings) {
	public Resolution {
		loaded = List.copyOf(loaded);
		disabled = List.copyOf(disabled);
		replaced = Collections.unmodifiableMap(new LinkedHashMap<>(replaced));
		warnings = List.copyOf(warnings);
	}
}
