package io.github.cmdralph.fabricatedfml.core.translate;

import java.nio.file.Path;

import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;

/**
 * A jar with mods of the platform.
 *
 * @param path   what is read and put on the class path: the jar as found, or the copy of it with the game's names
 * @param sha256 the hash of the jar as found, which is what it is
 * @param found  the jar as found: in the mods folder, or in the cache when another jar bundles it
 */
public record ModJar(Candidate candidate, Path path, String sha256, Path found) {
	/** One that is used as it is. */
	public ModJar(Candidate candidate, Path path, String sha256) {
		this(candidate, path, sha256, path);
	}

	public ModFile file() {
		return candidate.file();
	}

	/** What tells the contents of {@link #path} from other contents, for what is kept of them. */
	String content() {
		return path.equals(found) ? sha256 : sha256 + " " + TranslationCache.nestedSha(path);
	}
}
