package io.github.cmdralph.fabricatedfml.core.translate;

import java.nio.file.Path;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;

/**
 * A jar with mods of the platform, as found: in the mods folder, or in the cache when another jar bundles it.
 *
 * @param outermost the one in the mods folder that brings this one, or itself
 */
public record ModJar(Candidate candidate, Path path, String sha256, Candidate outermost) {
	public ModFile file() {
		return candidate.file();
	}
}
