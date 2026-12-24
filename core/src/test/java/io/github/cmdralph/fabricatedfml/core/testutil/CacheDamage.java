package io.github.cmdralph.fabricatedfml.core.testutil;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;

/** Damages a cached file where a file system's stamp doesn't tell: Windows has neither change time nor file key. */
public final class CacheDamage {
	private CacheDamage() {
	}

	/** Puts other bytes in a file and has the saved index remember the file as it is then, with the hash it had. */
	public static void keepingTheStamp(Path cacheRoot, Path file, byte[] content) throws IOException {
		String remembered = TranslationCache.stamp(file);
		Files.write(file, content);
		Path index = cacheRoot.resolve("index.json");
		String saved = Files.readString(index);
		assertTrue(saved.contains(remembered), "the saved index holds the file's stamp");
		Files.writeString(index, saved.replace(remembered, TranslationCache.stamp(file)));
	}
}
