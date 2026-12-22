package io.github.cmdralph.fabricatedfml.core.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/** A cache folder that can't be written ends the launch, saying which folder it is and what to do. */
class CacheFolderTest {
	@TempDir
	Path game;

	/** A file where a folder of the cache was: nothing can be written there, on every system and as any user. */
	private static void block(TranslationCache cache, String folder) throws IOException {
		Path path = cache.root().resolve(folder);
		try (Stream<Path> inside = Files.list(path)) {
			assertEquals(0, inside.count());
		}
		Files.delete(path);
		Files.writeString(path, "in the way");
	}

	private static void saysWhatToDo(TranslationCache cache, Executable write) {
		CacheException failure = assertThrows(CacheException.class, write);
		String message = failure.getMessage();
		assertTrue(message.contains(cache.root().toString()) && message.contains("disk") && message.contains("start the game again"), message);
		assertTrue(failure.getCause() instanceof IOException, String.valueOf(failure.getCause()));
	}

	@Test
	void everyKindOfWriteNamesTheFolderAndWhatToDo() throws IOException {
		TranslationCache cache = new TranslationCache(game, true, true);
		block(cache, "entries");
		block(cache, "nested");
		block(cache, "blobs");
		saysWhatToDo(cache, () -> cache.store("mod-1", Map.of("overlay.jar", new byte[] {1}), Map.of()));
		saysWhatToDo(cache, () -> cache.storeNested(new byte[] {1}));
		saysWhatToDo(cache, () -> cache.storeNested(out -> out.write(1), "parent", "inner.jar"));
		saysWhatToDo(cache, () -> cache.storeBlob("table", new byte[] {1}));
		block(cache, "tmp");
		saysWhatToDo(cache, () -> cache.store("mod-1", Map.of(), Map.of()));
		saysWhatToDo(cache, () -> cache.storeNested(out -> out.write(1), "parent", "inner.jar"));
	}

	@Test
	void aFolderThatCantBeSetUpSaysTheSame() throws IOException {
		Files.writeString(game.resolve(".fabricated-fml"), "in the way");
		IOException failure = assertThrows(IOException.class, () -> new TranslationCache(game, true, true));
		String message = failure.getMessage();
		assertTrue(message.contains(game.toRealPath().resolve(".fabricated-fml").toString()) && message.contains("start the game again"), message);
	}

	/** What can't be read out of a jar is that jar's fault, not the cache folder's. */
	@Test
	void contentThatCantBeReadIsNotBlamedOnTheFolder() throws IOException {
		TranslationCache cache = new TranslationCache(game, true, true);
		IOException damaged = new IOException("damaged entry");
		assertSame(damaged, assertThrows(IOException.class, () -> cache.storeNested(out -> {
			out.write(1);
			throw damaged;
		}, "parent", "inner.jar")));
	}

	@Test
	void aWriteThatFailsIsNoticed() throws IOException {
		WatchedOutput full = new WatchedOutput(new OutputStream() {
			@Override
			public void write(int b) throws IOException {
				throw new IOException("no space left");
			}
		});
		assertThrows(IOException.class, () -> full.write(new byte[] {1, 2}));
		assertTrue(full.failed());
		assertFalse(new WatchedOutput(OutputStream.nullOutputStream()).failed());
	}
}
