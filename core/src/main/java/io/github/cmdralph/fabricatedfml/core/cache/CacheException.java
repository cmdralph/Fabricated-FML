package io.github.cmdralph.fabricatedfml.core.cache;

import java.io.IOException;
import java.nio.file.Path;

/**
 * The cache couldn't be written. No mod is to blame, so this is no {@link IOException}, which would leave a mod out: it
 * ends the launch, and its message is what the player reads.
 */
public final class CacheException extends RuntimeException {
	private static final long serialVersionUID = 1L;

	CacheException(Path folder, IOException cause) {
		super(message(folder, cause), cause);
	}

	static String message(Path folder, IOException cause) {
		return "Fabricated-FML can't write to its cache folder " + folder + " (" + cause + "). Close other games that run in"
				+ " this folder, free some disk space or make the folder writable, then start the game again. The folder may be deleted: it is built anew.";
	}
}
