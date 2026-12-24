package io.github.cmdralph.fabricatedfml.core.resolve;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;

/**
 * One jar whose metadata was read. {@code source} is what the player sees: {@code example-1.0.jar > nested.jar}. Each is
 * equal to itself only: to compare or hash all its metadata, once for each of its dependencies, may take minutes.
 *
 * @param jar    the name of the one in the mods folder that brings it, or its own
 * @param parent the mod that bundles it; null if none does, or a jar that is no mod
 * @param tree   what the platform's lists hold of the jar; null stands for one that calls its mods mods and bundles nothing
 */
public record Candidate(ModFile file, String source, boolean nested, String jar, Candidate parent, JarTree tree) {
	public Candidate(ModFile file, String source, boolean nested, String jar) {
		this(file, source, nested, jar, null);
	}

	public Candidate(ModFile file, String source, boolean nested, String jar, Candidate parent) {
		this(file, source, nested, jar, parent, null);
	}

	@Override
	public boolean equals(Object other) {
		return this == other;
	}

	@Override
	public int hashCode() {
		return System.identityHashCode(this);
	}
}
