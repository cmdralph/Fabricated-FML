package io.github.cmdralph.fabricatedfml.core.cache;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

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

	/** Two launches find the same folder in the way; the other has moved it off before this one could. */
	@Test
	void aFolderThatAnotherLaunchJustSetAsideIsNoFault() throws IOException {
		TranslationCache cache = cache();
		Path folder = Files.createDirectory(jar(cache));
		cache.mover = (source, target, options) -> {
			if (source.equals(folder) && Files.isDirectory(source)) {
				Files.delete(source);
				throw new NoSuchFileException(source.toString());
			}
			Files.move(source, target, options);
		};
		assertArrayEquals(DATA, Files.readAllBytes(cache.storeNested(DATA)));
	}

	@Test
	void aJarThatCantBeMovedForAMomentIsMovedThen() throws IOException {
		TranslationCache cache = cache();
		int[] moves = {0};
		cache.mover = (source, target, options) -> {
			if (++moves[0] == 1) throw new DirectoryNotEmptyException(target.toString());
			Files.move(source, target, options);
		};
		assertArrayEquals(DATA, Files.readAllBytes(cache.storeNested(DATA)));
	}

	/** Its record is the same as the damaged one's, which this launch had just read. */
	@Test
	void anEntryThatAnotherLaunchJustMadeAgainStays() throws IOException {
		TranslationCache cache = cache();
		Path dir = cache.store(NAME, FILES, Map.of()).dir();
		String stamp = TranslationCache.stamp(dir.resolve("entry.json"));
		Files.write(dir.resolve("overlay.jar"), new byte[] {9});
		assertTrue(cache().lookup(NAME).isEmpty());
		cache().store(NAME, FILES, Map.of());
		cache.setAsideIfStill(dir, stamp);
		assertTrue(cache().lookup(NAME).isPresent());
		cache.setAsideIfStill(dir, TranslationCache.stamp(dir.resolve("entry.json")));
		assertTrue(Files.notExists(dir));
	}

	/** Another launch takes it for unused, or damaged, before this one has noted what it moved there. */
	@Test
	void whatIsTakenAwayRightAfterItsMoveIsPutThereAgain() throws IOException {
		TranslationCache cache = cache();
		cache.mover = takenAwayOnce();
		assertArrayEquals(DATA, Files.readAllBytes(cache.storeNested(DATA)));
		Files.delete(jar(cache));
		cache.mover = takenAwayOnce();
		assertArrayEquals(DATA, Files.readAllBytes(cache.storeNested(out -> out.write(DATA), "parent", "a.jar")));
		cache.mover = takenAwayOnce();
		assertArrayEquals(DATA, Files.readAllBytes(cache.store(NAME, FILES, Map.of()).file("overlay.jar")));
		try (var left = Files.list(cache.root().resolve("tmp"))) {
			assertEquals(0, left.count(), "no temporary file is left");
		}
	}

	@Test
	void whatIsMadeFromAChangedJarIsNotPutInThePlaceOfTheOther() throws IOException {
		TranslationCache cache = cache();
		cache.mover = takenAwayOnce();
		byte[] last = {0};
		assertThrows(CacheException.class, () -> cache.storeNested(out -> out.write(++last[0]), "parent", "a.jar"));
	}

	private static TranslationCache.Mover takenAwayOnce() {
		int[] moves = {0};
		return (source, target, options) -> {
			Files.move(source, target, options);
			if (++moves[0] == 1) CacheFiles.deleteQuietly(target);
		};
	}

	/** Other launches kept replacing the entry, and the last one's stands when this one has tried as often as it does. */
	@Test
	void anEntryAnotherLaunchStoredAtTheLastAttemptIsUsed() throws IOException {
		TranslationCache cache = cache();
		int[] moves = {0};
		cache.mover = (source, target, options) -> {
			if (++moves[0] == 3) {
				Files.createDirectory(target);
				try (Stream<Path> files = Files.list(source)) {
					for (Path file : files.toList()) Files.copy(file, target.resolve(file.getFileName()));
				}
			}
			throw new DirectoryNotEmptyException(target.toString());
		};
		assertArrayEquals(DATA, Files.readAllBytes(cache.store(NAME, FILES, Map.of()).file("overlay.jar")));
	}

	@Test
	void anEntryThatNeverGetsIntoItsPlaceEndsTheLaunch() throws IOException {
		TranslationCache cache = cache();
		cache.mover = (source, target, options) -> {
			throw new DirectoryNotEmptyException(target.toString());
		};
		assertThrows(CacheException.class, () -> cache.store(NAME, FILES, Map.of()));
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

	@Test
	void whereNoTraceCanBeLeftTheLaunchGoesOn() throws IOException {
		Path root = storeAndLeaveUnused();
		takeRights(root, "r-x------");
		try {
			RunningLaunch running = new RunningLaunch(root);
			assertEquals(List.of(), traces(root));
			assertFalse(running.beside());
			running.end();
		} finally {
			Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwx------"));
		}
	}

	/** Left like that by a copy or a tool, any of them ended every launch. */
	@Test
	void theCachesOwnFoldersWithoutRightsAreRepaired() throws IOException {
		for (String folder : List.of("entries", "nested", "tmp", "", "..")) {
			TranslationCache first = cache();
			first.store(NAME, FILES, Map.of());
			first.finish(5);
			takeRights(first.root().resolve(folder).normalize(), "---------");

			TranslationCache next = cache();
			assertTrue(next.lookup(NAME).isPresent(), folder);
			assertArrayEquals(DATA, Files.readAllBytes(next.storeNested(DATA)));
			next.finish(5);
			assertEquals(List.of(), next.notes(), folder);
		}
	}

	/** Each launch went on, but none could save what it used: every jar was read again, and nothing was ever cleaned. */
	@Test
	void aFolderInThePlaceOfTheIndexIsSetAside() throws IOException {
		TranslationCache cache = cache();
		Path index = cache.root().resolve("index.json");
		Files.write(Files.createDirectory(index).resolve("inside"), DATA);
		cache.finish(5);
		assertTrue(Files.isRegularFile(index), cache.notes().toString());
	}

	private static final String NAME = TranslationCache.entryName("old_mod", "ef".repeat(32));

	/**
	 * An entry and a nested jar that the launches since have not used, so that the next cleanup deletes them.
	 *
	 * @return the cache's folder: no cache is made only to look, as each counts as running until it has finished
	 */
	private Path storeAndLeaveUnused() throws IOException {
		TranslationCache first = cache();
		first.store(NAME, FILES, Map.of());
		first.storeNested(DATA);
		first.finish(1);
		cache().finish(1);
		return first.root();
	}

	private static boolean entryThere(Path root) {
		return Files.exists(root.resolve("entries").resolve(NAME));
	}

	private static boolean jarThere(Path root) {
		return Files.exists(root.resolve("nested").resolve(Hashing.sha256(DATA) + ".jar"));
	}

	/** As a copy of the game folder may leave it: found under its own name, and counted as never used under the other. */
	@Test
	void anEntryWhoseFolderGotCapitalsIsNotDeletedWhileUsed() throws IOException {
		TranslationCache first = cache();
		Path entries = first.root().resolve("entries");
		first.store(NAME, FILES, Map.of());
		first.finish(1);
		Files.move(entries.resolve(NAME), entries.resolve("renaming"));
		Files.move(entries.resolve("renaming"), entries.resolve(NAME.toUpperCase(Locale.ROOT)));
		assumeTrue(Files.isDirectory(entries.resolve(NAME)), "names are told apart by case here, so it isn't found");
		for (int launch = 0; launch < 4; launch++) {
			TranslationCache cache = cache();
			assertTrue(cache.lookup(NAME).isPresent(), "launch " + launch);
			cache.finish(1);
			assertTrue(entryThere(first.root()), "launch " + launch + " " + cache.notes());
		}
		cache().finish(1);
		cache().finish(1);
		assertFalse(entryThere(first.root()), "unused, it goes");
	}

	private interface Take {
		void from(TranslationCache cache) throws IOException;
	}

	/** Another launch, which has not saved yet what it used, when this one cleans up. */
	private void isSpared(Take take) throws IOException {
		Path root = storeAndLeaveUnused();
		TranslationCache other = cache();
		TranslationCache cleaning = cache();
		take.from(other);
		cleaning.finish(1);
		assertTrue(entryThere(root) && jarThere(root), "nothing is deleted while another launch runs");
		// Once it has saved what it took, the rest goes.
		other.finish(1);
		assertFalse(entryThere(root) && jarThere(root), "what wasn't taken goes");
		assertTrue(entryThere(root) || jarThere(root), "what was stays");
	}

	@Test
	void anEntryAnotherLaunchJustFoundIsSpared() throws IOException {
		isSpared(other -> assertTrue(other.lookup(NAME).isPresent()));
	}

	@Test
	void anEntryAnotherLaunchJustFoundStoredIsSpared() throws IOException {
		isSpared(other -> other.store(NAME, FILES, Map.of()));
	}

	@Test
	void aNestedJarAnotherLaunchJustFoundIsSpared() throws IOException {
		isSpared(other -> assertTrue(other.storedNested(Hashing.sha256(DATA)).isPresent()));
	}

	@Test
	void aNestedJarAnotherLaunchJustStoredAgainIsSpared() throws IOException {
		isSpared(other -> other.storeNested(DATA));
	}

	/** One that ended before it saved anything holds up the cleanup for an hour, not for good. */
	@Test
	void aLaunchThatNeverEndedStopsCountingAfterAnHour() throws IOException {
		Path root = storeAndLeaveUnused();
		assertEquals(List.of(), traces(root), "a launch that ended leaves none");
		cache();
		cache().finish(1);
		assertTrue(entryThere(root) && jarThere(root));
		for (Path trace : traces(root)) Files.setLastModifiedTime(trace, FileTime.fromMillis(System.currentTimeMillis() - 2 * 60 * 60 * 1000L));
		cache().finish(1);
		assertFalse(entryThere(root) || jarThere(root));
		assertEquals(List.of(), traces(root));
	}

	/** A trace left in the cache's folder, {@code minutes} from now by its time; a folder, which may hold something. */
	private static Path trace(Path root, long minutes, boolean folder) throws IOException {
		Path trace = root.resolve("launch-1.running");
		if (folder) Files.createDirectories(trace.resolve("kept"));
		if (folder) Files.write(trace.resolve("kept").resolve("inside"), DATA);
		else Files.createFile(trace);
		Files.setLastModifiedTime(trace, FileTime.fromMillis(System.currentTimeMillis() + minutes * 60 * 1000L));
		return trace;
	}

	/** As one that crashed while the computer's clock was a year ahead: nothing was cleaned for that year. */
	@Test
	void aTraceFromFarInTheFutureDoesntCount() throws IOException {
		Path root = storeAndLeaveUnused();
		Path trace = trace(root, 365 * 24 * 60, false);
		cache().finish(1);
		assertFalse(entryThere(root) || jarThere(root));
		assertFalse(Files.exists(trace));
	}

	@Test
	void aTraceALittleInTheFutureStillCounts() throws IOException {
		Path root = storeAndLeaveUnused();
		trace(root, 10, false);
		cache().finish(1);
		assertTrue(entryThere(root) && jarThere(root));
	}

	@Test
	void anOldFolderInThePlaceOfATraceDoesntCount() throws IOException {
		Path root = storeAndLeaveUnused();
		trace(root, -120, true);
		cache().finish(1);
		assertFalse(entryThere(root) || jarThere(root));
	}

	@Test
	void anOldTraceThatCantBeDeletedDoesntCount() throws IOException {
		Path root = storeAndLeaveUnused();
		Path kept = trace(root, -120, true).resolve("kept");
		takeRights(kept, "r-x------");
		try {
			cache().finish(1);
			assertFalse(entryThere(root) || jarThere(root));
		} finally {
			Files.setPosixFilePermissions(kept, PosixFilePermissions.fromString("rwx------"));
		}
	}

	private static List<Path> traces(Path root) throws IOException {
		try (Stream<Path> all = Files.list(root)) {
			return all.filter(file -> file.toString().endsWith(".running")).toList();
		}
	}

	/** A launch that finds everything there goes on where it can't write. */
	@Test
	void whereTheCacheCantBeWrittenItStillServes() throws IOException {
		Path root = storeAndLeaveUnused();
		TranslationCache cache = cache();
		takeRights(root, "r-x------");
		try {
			assertTrue(cache.lookup(NAME).isPresent());
			assertTrue(cache.storedNested(Hashing.sha256(DATA)).isPresent());
			cache.finish(1);
		} finally {
			Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwx------"));
		}
	}
}
