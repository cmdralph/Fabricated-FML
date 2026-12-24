package io.github.cmdralph.fabricatedfml.core.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.archive.Hashing;

/** The index remembers the hash of a file only once that file is on the disk, where a power cut can't empty it. */
class CacheFlushTest {
	private static final Map<String, byte[]> FILES = Map.of("overlay.jar", new byte[] {1}, "mod.classtweaker", new byte[] {2});
	private static final String NAME = TranslationCache.entryName("my_mod", "ab".repeat(32));

	@TempDir
	Path game;

	/** What a cache flushed, in order. */
	private final List<Path> flushed = Collections.synchronizedList(new ArrayList<>());
	private boolean indexWasThere;

	private TranslationCache cache() throws IOException {
		TranslationCache cache = new TranslationCache(game, true, true);
		cache.written.flusher = file -> {
			indexWasThere |= Files.exists(cache.root().resolve("index.json"));
			flushed.add(file);
		};
		return cache;
	}

	private static List<Path> store(TranslationCache cache) throws IOException {
		TranslationCache.Entry entry = cache.store(NAME, FILES, Map.of());
		Path jar = cache.storeNested(new byte[] {3});
		Path copied = cache.storeNested(out -> out.write(4), "parent", "a.jar");
		return List.of(entry.file("overlay.jar"), entry.file("mod.classtweaker"), jar, copied);
	}

	@Test
	void whatALaunchWroteIsFlushedBeforeTheIndexThatRemembersIt() throws IOException {
		TranslationCache cache = cache();
		List<Path> written = store(cache);
		assertEquals(List.of(), flushed, "only where the index is saved");
		cache.finish(5);

		assertFalse(indexWasThere, "the index is moved into place last");
		assertEquals(written.size() + 1, flushed.size(), flushed.toString());
		assertTrue(flushed.subList(0, written.size()).containsAll(written), flushed.toString());
		assertTrue(flushed.get(written.size()).getFileName().toString().startsWith(".index.json"), "the index itself, before it is moved");
	}

	@Test
	void aLaunchThatWroteNothingFlushesNothing() throws IOException {
		TranslationCache first = cache();
		store(first);
		first.finish(5);
		flushed.clear();

		TranslationCache next = cache();
		assertTrue(next.lookup(NAME).isPresent());
		assertTrue(next.storedNested(Hashing.sha256(new byte[] {3})).isPresent());
		next.storeNested(new byte[] {3});
		next.finish(5);
		assertEquals(List.of(), flushed);
	}

	@Test
	void aFileThatCantBeFlushedIsNotRemembered() throws IOException {
		TranslationCache cache = cache();
		cache.written.flusher = file -> {
			if (file.endsWith("overlay.jar")) throw new IOException("no room");
		};
		List<Path> written = store(cache);
		cache.finish(5);

		String index = Files.readString(cache.root().resolve("index.json"));
		assertFalse(index.contains("overlay.jar"), index);
		assertTrue(index.contains(TranslationCache.stamp(written.get(2))), "the others are");
	}
}
