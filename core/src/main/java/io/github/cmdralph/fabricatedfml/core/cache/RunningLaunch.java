package io.github.cmdralph.fabricatedfml.core.cache;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * The trace a launch leaves in the cache's folder, there from before it takes anything until it has saved what it used.
 * Until then the cleanup of another launch sharing the game directory can't tell what is in use.
 */
final class RunningLaunch {
	private static final String SUFFIX = ".running";
	/** After this a launch is taken to have ended without saving; a trace as far ahead is from a clock that was wrong. */
	private static final long LIMIT_MS = 60 * 60 * 1000L;

	private final Path root;
	/** Null where none could be written: a launch that finds everything there goes on without. */
	private final Path trace;

	RunningLaunch(Path root) {
		this.root = root;
		Path written = null;
		try {
			written = Files.createTempFile(root, "launch-", SUFFIX);
		} catch (IOException e) {
			// As above.
		}
		this.trace = written;
	}

	/** Whether another launch may be running; also where that can't be told. */
	boolean beside() {
		try (DirectoryStream<Path> traces = Files.newDirectoryStream(root, "*" + SUFFIX)) {
			for (Path other : traces) {
				if (other.equals(trace)) continue;
				try {
					if (Math.abs(System.currentTimeMillis() - Files.getLastModifiedTime(other, LinkOption.NOFOLLOW_LINKS).toMillis()) <= LIMIT_MS) return true;
					// Left by one that never got to its end. One that can't be deleted counts no more either.
					CacheFiles.deleteQuietly(other);
				} catch (NoSuchFileException e) {
					// It has ended meanwhile.
				}
			}
			return false;
		} catch (IOException | DirectoryIteratorException e) {
			return true;
		}
	}

	void end() {
		if (trace != null) CacheFiles.deleteQuietly(trace);
	}
}
