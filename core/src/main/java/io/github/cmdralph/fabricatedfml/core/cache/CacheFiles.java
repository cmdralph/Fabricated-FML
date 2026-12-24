package io.github.cmdralph.fabricatedfml.core.cache;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

/** The single folders of the cache, in the player's game directory: links, which it never goes through, and rights. */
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

	/** Whether {@code path}, which may lead nowhere, is a symbolic link or a Windows junction. */
	static boolean isLink(Path path) throws IOException {
		BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		return attrs.isSymbolicLink() || attrs.isOther() || leavesItsParent(path);
	}

	/**
	 * Gives the owner of a folder the rights it lacks, where the file system has such rights: without them it can't be read
	 * or written, nor moved out of the way.
	 */
	static void giveRights(Path folder) {
		if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) return;
		try {
			Set<PosixFilePermission> rights = new HashSet<>(Files.getPosixFilePermissions(folder, LinkOption.NOFOLLOW_LINKS));
			if (rights.addAll(EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE))) {
				Files.setPosixFilePermissions(folder, rights);
			}
		} catch (IOException | UnsupportedOperationException e) {
			// What is done with the folder next says what is wrong.
		}
	}
}
