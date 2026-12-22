package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which jars load and which don't.
 *
 * @param loaded  in load order, dependencies first
 * @param because for each jar that is left out on account of others: those others, which may be left out themselves
 */
public record Resolution(List<Candidate> loaded, List<Rejection> disabled, List<String> warnings, Map<Candidate, Set<Candidate>> because) {
	public Resolution {
		loaded = List.copyOf(loaded);
		disabled = List.copyOf(disabled);
		warnings = List.copyOf(warnings);
		because = Map.copyOf(because);
	}
}
