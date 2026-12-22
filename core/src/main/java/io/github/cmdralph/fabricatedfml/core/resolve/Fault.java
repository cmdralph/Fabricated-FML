package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.HashSet;
import java.util.Set;

/**
 * Why a jar can't be loaded.
 *
 * @param because the others whose presence is the reason; empty when it can't be loaded without them either
 */
public record Fault(String reason, Set<Candidate> because) {
	public Fault {
		because = Set.copyOf(because);
	}

	public Fault(String reason) {
		this(reason, Set.of());
	}

	/** The same on account of these too. */
	public Fault and(Set<Candidate> others) {
		if (because.containsAll(others)) return this;
		Set<Candidate> all = new HashSet<>(because);
		all.addAll(others);
		return new Fault(reason, all);
	}
}
