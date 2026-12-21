package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.List;

/** {@code loaded} is in load order, dependencies first. */
public record Resolution(List<Candidate> loaded, List<Rejection> disabled, List<String> warnings) {
	public Resolution {
		loaded = List.copyOf(loaded);
		disabled = List.copyOf(disabled);
		warnings = List.copyOf(warnings);
	}
}
