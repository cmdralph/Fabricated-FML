package io.github.cmdralph.fabricatedfml.core.cache;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** The folders of the cache, in the player's game directory, none of which may be a link. */
final class CacheFiles {
	private CacheFiles() {
	}

	/** Creates each directory from {@code realBase} (a real path) down to {@code dir}, refusing a link of any kind among them. */
	static void createRealDirectories(Path realBase, Path dir) throws IOException {
		Path p = realBase;
		for (Path part : realBase.relativize(dir)) {
			p = p.resolve(part);
			createRealDirectory(p);
		}
	}

	/** Creates {@code p}, whose parent is a real directory, refusing it where it is a link of any kind. */
	static void createRealDirectory(Path p) throws IOException {
		if (Files.isSymbolicLink(p)) throw new IOException("Refusing to use a cache path containing a symbolic link: " + p);
		if (Files.exists(p, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
			throw new IOException("Cache path component is not a directory: " + p);
		}
		Files.createDirectories(p);
		// A Windows junction is no symbolic link to Java, but its real path is elsewhere.
		if (leavesItsParent(p)) throw new IOException("Refusing to use a cache path containing a link: " + p);
	}

	/** Whether {@code path}'s real path isn't its real parent's with its own name: it is a link (or junction). */
	static boolean leavesItsParent(Path path) throws IOException {
		Path parent = path.toAbsolutePath().getParent();
		return parent != null && !path.toRealPath().equals(parent.toRealPath().resolve(path.getFileName().toString()));
	}
}
