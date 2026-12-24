package io.github.cmdralph.fabricatedfml.core.cache;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.archive.Hashing;

/** What is in the cache's way is set aside or repaired, rather than ending the launch or being redone at each one. */
class CacheRepairTest {
	private static final byte[] DATA = {4, 5, 6};
	private static final Map<String, byte[]> FILES = Map.of("overlay.jar", DATA);

	@TempDir
	Path game;

	private TranslationCache cache() throws IOException {
		return new TranslationCache(game, true, true);
	}

	/** Where {@link #DATA} is stored as a nested jar. */
	private static Path jar(TranslationCache cache) {
		return cache.root().resolve("nested").resolve(Hashing.sha256(DATA) + ".jar");
	}

	/** Takes all rights from a folder, which only some file systems and users can be kept out by. */
	private static void takeRights(Path folder, String left) throws IOException {
		assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
		Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString(left));
		assumeTrue(!Files.isWritable(folder), "not as a user who may write anywhere");
	}

	private static void storesBothWays(TranslationCache cache) throws IOException {
		assertTrue(cache.storedNested(Hashing.sha256(DATA)).isEmpty());
		assertArrayEquals(DATA, Files.readAllBytes(cache.storeNested(DATA)));
		assertTrue(cache.storedNested(Hashing.sha256(DATA)).isPresent());
	}

	@Test
	void aFolderInThePlaceOfACachedJarIsSetAside() throws IOException {
		TranslationCache cache = cache();
		Files.write(Files.createDirectory(jar(cache)).resolve("inside"), DATA);
		storesBothWays(cache);
		Files.delete(jar(cache));
		Files.createDirectory(jar(cache));
		assertArrayEquals(DATA, Files.readAllBytes(cache.storeNested(out -> out.write(DATA), "parent", "a.jar")));
		try (var left = Files.list(cache.root().resolve("tmp"))) {
			assertEquals(0, left.count(), "what was set aside is deleted");
		}
	}

	@Test
	void aFolderWithoutRightsInThePlaceOfACachedJarIsSetAside() throws IOException {
		TranslationCache cache = cache();
		takeRights(Files.createDirectory(jar(cache)), "---------");
		storesBothWays(cache);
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

	private void storesAgain(String left, Map<String, Object> record) throws IOException {
		String name = TranslationCache.entryName("my_mod", "ab".repeat(32));
		Path dir = cache().store(name, FILES, Map.of("by", "first")).dir();
		takeRights(dir, left);
		TranslationCache next = cache();
		next.lookup(name);
		next.store(name, FILES, record);
		assertEquals(record, Map.of("by", cache().lookup(name).orElseThrow().metadata().get("by")));
		assertArrayEquals(DATA, Files.readAllBytes(dir.resolve("overlay.jar")));
	}

	@Test
	void anEntrysFolderWithoutRightsIsRepaired() throws IOException {
		storesAgain("---------", Map.of("by", "first"));
	}

	/** Its record can't be written over, and it can't be moved out of the way. */
	@Test
	void anEntrysFolderThatCantBeWrittenIsRepaired() throws IOException {
		storesAgain("r-x------", Map.of("by", "second"));
	}

	/** Stores the entry, has {@code link} replace a part of it with a link, and stores it again, as a launch would. */
	private void replacesTheLink(Path elsewhere, String part) throws IOException {
		String name = TranslationCache.entryName("my_mod", "ab".repeat(32));
		Path dir = cache().store(name, FILES, Map.of("by", "first")).dir();
		Path link = dir.resolve(part).normalize();
		Path target = elsewhere.resolve("target");
		Files.move(link, target);
		Files.createSymbolicLink(link, target);
		byte[] record = Files.readAllBytes(dir.resolve("entry.json"));

		TranslationCache next = cache();
		assertTrue(next.lookup(name).isEmpty(), "a link is never used");
		next.store(name, FILES, Map.of("by", "first"));
		assertTrue(cache().lookup(name).isPresent());
		assertFalse(Files.isSymbolicLink(link));
		assertArrayEquals(record, Files.readAllBytes(Files.isDirectory(target) ? target.resolve("entry.json") : target));
		if (Files.isDirectory(target)) assertArrayEquals(DATA, Files.readAllBytes(target.resolve("overlay.jar")));
	}

	@Test
	void anEntrysFolderThatIsALinkIsReplaced(@TempDir Path elsewhere) throws IOException {
		replacesTheLink(elsewhere, "");
	}

	@Test
	void anEntrysRecordThatIsALinkIsReplaced(@TempDir Path elsewhere) throws IOException {
		replacesTheLink(elsewhere, "entry.json");
	}

	@Test
	void aLinkThatLeadsNowhereInThePlaceOfAnEntryIsReplaced() throws IOException {
		String name = TranslationCache.entryName("my_mod", "cd".repeat(32));
		TranslationCache cache = cache();
		Files.createSymbolicLink(cache.root().resolve("entries").resolve(name), game.resolve("nowhere"));
		cache.store(name, FILES, Map.of());
		assertTrue(cache().lookup(name).isPresent());
		assertFalse(Files.exists(game.resolve("nowhere")));
	}
}
