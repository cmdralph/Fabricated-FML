package io.github.cmdralph.fabricatedfml.core.cache;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.testutil.CacheDamage;

/** A launch reads the cache's files before it uses them, unless it is like the last one and the game worked with that. */
class TrustTest {
	private static final String NAME = TranslationCache.entryName("my_mod", "ab".repeat(32));
	private static final Map<String, byte[]> FILES = Map.of("overlay.jar", new byte[] {1, 2, 3});
	private static final byte[] NESTED = {4, 5, 6};

	@TempDir
	Path game;
	private Path root;

	/** A launch that stores two files and leads to a game that works. */
	@BeforeEach
	void firstLaunch() throws IOException {
		TranslationCache cache = new TranslationCache(game, true, true);
		root = cache.root();
		assertFalse(cache.trust("mods", true), "nothing vouches for an empty cache");
		cache.store(NAME, FILES, Map.of());
		cache.storeNested(NESTED);
		end(cache, "given").run();
	}

	private static Runnable end(TranslationCache cache, String given) {
		cache.endsWith(given);
		cache.finish(5);
		return cache.worked();
	}

	private Path overlay() {
		return root.resolve("entries").resolve(NAME).resolve("overlay.jar");
	}

	private Path nested() {
		return root.resolve("nested").resolve(Hashing.sha256(NESTED) + ".jar");
	}

	private TranslationCache next(boolean trusted) throws IOException {
		TranslationCache cache = new TranslationCache(game, true, true);
		assertEquals(trusted, cache.trust("mods", true));
		return cache;
	}

	@Test
	void aLaunchLikeTheLastOneTrustsTheCache() throws IOException {
		CacheDamage.keepingTheStamp(root, overlay(), new byte[] {9, 9, 9});
		TranslationCache cache = next(true);
		assertTrue(cache.lookup(NAME).isPresent(), "it is not read");
		assertTrue(cache.storedNested(Hashing.sha256(NESTED)).isPresent());
		cache.storeNested(NESTED);
		end(cache, "given").run();
		next(true);
	}

	@Test
	void aLaunchOfAnotherKindReadsWhatItUses() throws IOException {
		CacheDamage.keepingTheStamp(root, overlay(), new byte[] {9, 9, 9});
		CacheDamage.keepingTheStamp(root, nested(), new byte[] {9});
		TranslationCache cache = new TranslationCache(game, true, true);
		assertFalse(cache.trust("other mods", true));
		assertTrue(cache.lookup(NAME).isEmpty());
		assertTrue(cache.storedNested(Hashing.sha256(NESTED)).isEmpty());
		cache.store(NAME, FILES, Map.of());
		assertArrayEquals(NESTED, Files.readAllBytes(cache.storeNested(NESTED)));
		assertArrayEquals(FILES.get("overlay.jar"), Files.readAllBytes(overlay()));
	}

	@Test
	void aLaunchThatAsksForNoTrustReadsWhatItUses() throws IOException {
		CacheDamage.keepingTheStamp(root, overlay(), new byte[] {9, 9, 9});
		assertTrue(new TranslationCache(game, true, true).lookup(NAME).isEmpty());
	}

	@Test
	void theGameHasToWorkEachTime() throws IOException {
		end(next(true), "given");
		// It crashed as it started.
		TranslationCache checked = next(false);
		Runnable worked = end(checked, "given");
		next(false);
		worked.run();
		next(true);
	}

	/** The game may have been closed as usual though it met a damaged file, so that isn't believed for ever. */
	@Test
	void afterSomeLaunchesTheCacheIsReadAgain() throws IOException {
		CacheDamage.keepingTheStamp(root, overlay(), new byte[] {9, 9, 9});
		for (int i = 0; i < Mark.MAX_IN_A_ROW; i++) end(next(true), "given").run();
		TranslationCache reading = next(false);
		assertTrue(reading.lookup(NAME).isEmpty());
		reading.store(NAME, FILES, Map.of());
		end(reading, "given").run();
		next(true);
	}

	@Test
	void whoTrustsTheCacheStoresNothing() throws IOException {
		TranslationCache cache = next(true);
		assertThrows(UnlikeLastLaunch.class, () -> cache.store("another", FILES, Map.of()));
		assertThrows(UnlikeLastLaunch.class, () -> cache.storeNested(new byte[] {7}));
		assertThrows(UnlikeLastLaunch.class, () -> cache.storeNested(new byte[] {7}, "parent", "a.jar"));
		assertThrows(UnlikeLastLaunch.class, () -> cache.storeNested(out -> out.write(7), "parent", "a.jar"));
		assertThrows(UnlikeLastLaunch.class, () -> cache.endsWith("given"), "though each of these may have been caught");
		cache.abandon();
		try (Stream<Path> left = Files.list(root.resolve("tmp"))) {
			assertEquals(0, left.count());
		}
		try (Stream<Path> traces = Files.list(root)) {
			assertTrue(traces.noneMatch(file -> file.toString().endsWith(".running")));
		}
		TranslationCache again = new TranslationCache(game, true, true);
		again.store("another", FILES, Map.of());
	}

	@Test
	void whoTrustsTheCacheEndsLikeTheLastLaunch() throws IOException {
		TranslationCache cache = next(true);
		assertThrows(UnlikeLastLaunch.class, () -> cache.endsWith("something else"));
		cache.abandon();
		next(false);
	}

	@Test
	void withoutAnEndNothingVouches() throws IOException {
		TranslationCache unfinished = next(true);
		unfinished.endsWith("given");
		unfinished.worked().run();
		TranslationCache unsaid = next(false);
		unsaid.finish(5);
		unsaid.worked().run();
		next(false);
	}

	@Test
	void whatIsNotOnTheDiskIsNotTrusted() throws IOException {
		TranslationCache cache = next(true);
		cache.abandon();
		TranslationCache writing = next(false);
		writing.written.flusher = file -> {
			throw new IOException("no room");
		};
		writing.storeNested(new byte[] {7});
		end(writing, "given").run();
		next(false);
	}

	@Test
	void aFileThatAnotherLaunchLeftUnflushedIsFlushed() throws IOException {
		// It was stopped before its end.
		new TranslationCache(game, true, true).storeNested(new byte[] {7});
		TranslationCache cache = new TranslationCache(game, true, true);
		List<Path> flushed = Collections.synchronizedList(new ArrayList<>());
		cache.written.flusher = flushed::add;
		assertTrue(cache.storedNested(Hashing.sha256(new byte[] {7})).isPresent());
		assertTrue(cache.storedNested(Hashing.sha256(NESTED)).isPresent());
		cache.finish(5);
		assertTrue(flushed.contains(root.resolve("nested").resolve(Hashing.sha256(new byte[] {7}) + ".jar")));
		assertFalse(flushed.contains(nested()), "that one was on the disk already");
	}

	@Test
	void aMarkThatIsNoneVouchesForNothing() throws IOException {
		Path mark = root.resolve(Mark.FILE);
		assertTrue(Files.isRegularFile(mark));
		Files.write(mark, new byte[129]);
		TranslationCache cache = next(false);
		end(cache, "given").run();
		Files.delete(mark);
		Files.createDirectories(mark.resolve("full"));
		TranslationCache barred = next(false);
		end(barred, "given").run();
		next(false);
	}

	/** Whoever swaps mods to find out which one crashes the game isn't to meet the same damage once for each set. */
	@Test
	void onlyTheLastLaunchCounts() throws IOException {
		TranslationCache other = new TranslationCache(game, true, true);
		assertFalse(other.trust("other mods", true));
		end(other, "given");
		// It crashed.
		next(false);
	}

	/** The second try of a launch that was done twice reads all, and the launch after it needn't. */
	@Test
	void aLaunchMayBeForbiddenToTrust() throws IOException {
		TranslationCache first = next(true);
		first.abandon();
		Mark.take(root, "mods").putBack("given", false).run();
		TranslationCache second = new TranslationCache(game, true, true);
		assertFalse(second.trust("mods", false));
		end(second, "given").run();
		next(true);
	}
}
