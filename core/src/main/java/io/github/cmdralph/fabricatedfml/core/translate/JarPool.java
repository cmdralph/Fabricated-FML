package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;

/** Jars that are opened once, however many {@link OpenJars} they are in. Thread-safe. */
public final class JarPool implements Closeable {
	private final Map<Path, SafeArchive> archives = new HashMap<>();

	/** Null when the jar can't be opened any more, as another program changed it. */
	synchronized SafeArchive open(Path jar) {
		if (!archives.containsKey(jar)) {
			try {
				archives.put(jar, SafeArchive.open(jar, ArchiveLimits.DEFAULTS));
			} catch (IOException e) {
				archives.put(jar, null);
			}
		}
		return archives.get(jar);
	}

	@Override
	public synchronized void close() throws IOException {
		IOException failure = null;
		for (SafeArchive archive : archives.values()) {
			try {
				if (archive != null) archive.close();
			} catch (IOException e) {
				failure = e;
			}
		}
		if (failure != null) throw failure;
	}
}
