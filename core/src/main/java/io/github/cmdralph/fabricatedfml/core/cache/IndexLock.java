package io.github.cmdralph.fabricatedfml.core.cache;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * Held while a launch merges its use into the cache's index and cleans up, so launches sharing the directory take turns.
 * Closing its channel releases it.
 */
record IndexLock(FileChannel channel, FileLock lock) implements AutoCloseable {
	private static final String FILE = "index.lock";
	/** How long a launch waits for another to finish with the index before going ahead without the lock. */
	private static final long WAIT_MS = 5_000;

	/**
	 * The lock on the index of the cache at {@code root}, or null where the file system has none or another launch held it
	 * too long (then this one goes ahead without it, as before locks).
	 *
	 * @param notes gets a note where the wait was given up
	 */
	static IndexLock of(Path root, List<String> notes) {
		FileChannel channel = null;
		try {
			channel = FileChannel.open(root.resolve(FILE), StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
			long deadline = System.nanoTime() + WAIT_MS * 1_000_000;
			while (true) {
				FileLock lock = channel.tryLock();
				if (lock != null) return new IndexLock(channel, lock);
				if (System.nanoTime() > deadline) break;
				Thread.sleep(20);
			}
			notes.add("Another launch held the cache index for over " + WAIT_MS / 1000 + " s; saved it without waiting");
		} catch (IOException | OverlappingFileLockException | UnsupportedOperationException e) {
			// A file system without locks, or this JVM holding it already: as before locks.
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		closeQuietly(channel);
		return null;
	}

	@Override
	public void close() {
		closeQuietly(channel);
	}

	private static void closeQuietly(FileChannel channel) {
		if (channel == null) return;
		try {
			channel.close();
		} catch (IOException e) {
			// Nothing written through it.
		}
	}
}
