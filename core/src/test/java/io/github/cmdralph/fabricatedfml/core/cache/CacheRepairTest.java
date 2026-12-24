package io.github.cmdralph.fabricatedfml.core.cache;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.archive.Hashing;

/** What is in the cache's way doesn't end the launch. */
class CacheRepairTest {
	private static final byte[] DATA = {4, 5, 6};

	@TempDir
	Path game;

	private TranslationCache cache() throws IOException {
		return new TranslationCache(game, true, true);
	}

	/** Where {@link #DATA} is stored as a nested jar. */
	private static Path jar(TranslationCache cache) {
		return cache.root().resolve("nested").resolve(Hashing.sha256(DATA) + ".jar");
	}

	/** As Windows refuses to replace a file that is open: the other launch put it there just before. */
	@Test
	void aJarThatAnotherLaunchJustStoredAndHoldsOpenIsUsed() throws IOException {
		TranslationCache cache = cache();
		cache.mover = (source, target, options) -> {
			Files.copy(source, target);
			throw new AccessDeniedException(target.toString());
		};
		assertArrayEquals(DATA, Files.readAllBytes(cache.storeNested(DATA)));
		Files.delete(jar(cache));
		assertArrayEquals(DATA, Files.readAllBytes(cache.storeNested(out -> out.write(DATA), "parent", "a.jar")));
		assertEquals(jar(cache), cache.nested("parent", "a.jar").orElseThrow());
		try (var left = Files.list(cache.root().resolve("tmp"))) {
			assertEquals(0, left.count(), "no temporary file is left");
		}
	}

	@Test
	void aJarThatCantBePutInItsPlaceEndsTheLaunch() throws IOException {
		TranslationCache cache = cache();
		cache.mover = (source, target, options) -> {
			// Not the jar it should be.
			Files.write(target, new byte[] {1});
			throw new AccessDeniedException(target.toString());
		};
		assertThrows(CacheException.class, () -> cache.storeNested(DATA));
		Files.delete(jar(cache));
		assertThrows(CacheException.class, () -> cache.storeNested(out -> out.write(DATA), "parent", "a.jar"));
	}
}
