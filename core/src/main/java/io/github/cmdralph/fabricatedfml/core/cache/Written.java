package io.github.cmdralph.fabricatedfml.core.cache;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.cmdralph.fabricatedfml.core.archive.AtomicFiles;

/**
 * The files in the cache that this launch wrote, or found there with nothing remembered of them. A power cut can leave a file its length and time but not yet its bytes: the
 * index may remember the hash of one of these only once it is on the disk, or the damage would never be seen.
 */
final class Written {
	/** How a file gets to the disk: another only in the tests. */
	AtomicFiles.Step flusher = AtomicFiles::force;
	private final Set<String> files = ConcurrentHashMap.newKeySet();

	void add(String file) {
		files.add(file);
	}

	boolean isEmpty() {
		return files.isEmpty();
	}

	/** Gets them all to the disk, several at once, and returns those that couldn't be. */
	List<String> flush() {
		return files.parallelStream().filter(file -> {
			try {
				flusher.on(Path.of(file));
				return false;
			} catch (NoSuchFileException e) {
				// Damaged, and taken away since.
				return false;
			} catch (IOException e) {
				return true;
			}
		}).toList();
	}
}
