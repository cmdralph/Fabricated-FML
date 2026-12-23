package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.fabricmc.loader.impl.game.patch.GameTransformer;

class GameClassesTest {
	private static final byte[] LOADERS = {1};
	private static final byte[] OURS = {2};
	private static final byte[] BOTH = {3};

	@TempDir
	Path folder;
	private final GameTransformer transformer = new GameTransformer();
	private Path jar;

	@BeforeEach
	void patchedByLoader() throws IOException, ReflectiveOperationException {
		// As after Loader located its entry points, which is long before a mod's language adapter runs.
		set("patchedClasses", new HashMap<>(Map.of("a.Main", LOADERS, "a.Both", LOADERS)));
		set("entrypointsLocated", true);
		jar = folder.resolve("game.jar");
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
			for (Map.Entry<String, byte[]> entry : Map.of("b/Level.class", OURS, "a/Both.class", BOTH, "b/notes.txt", OURS).entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
			}
			zip.putNextEntry(new ZipEntry("b/"));
		}
	}

	private void set(String name, Object value) throws ReflectiveOperationException {
		Field field = GameTransformer.class.getDeclaredField(name);
		field.setAccessible(true);
		field.set(transformer, value);
	}

	@Test
	void loaderHandsOutOursBeforeItsOwn() throws IOException, ReflectiveOperationException {
		assertEquals(Map.of("a.Main", LOADERS, "a.Both", LOADERS), GameClasses.patchedByLoader(transformer));
		GameClasses.replace(transformer, jar, name -> name.equals("a.Main"));
		assertArrayEquals(OURS, transformer.transform("b.Level"));
		assertArrayEquals(BOTH, transformer.transform("a.Both"));
		assertArrayEquals(LOADERS, transformer.transform("a.Main"));
		assertNull(transformer.transform("b.Other"));
		assertNull(transformer.transform("b.notes.txt"));
		Map<String, byte[]> all = GameClasses.patchedByLoader(transformer);
		assertEquals(3, all.size());
		assertArrayEquals(BOTH, all.get("a.Both"));
	}

	@Test
	void aClassThatIsLoadedAlreadyStopsTheLaunch() {
		IllegalStateException late = assertThrows(IllegalStateException.class,
				() -> GameClasses.replace(transformer, jar, name -> name.equals("b.Level")));
		assertTrue(late.getMessage().contains("b.Level"), late.getMessage());
		assertArrayEquals(LOADERS, transformer.transform("a.Both"));
	}

	@Test
	void aFieldThatHoldsSomethingElseStopsTheLaunch() throws ReflectiveOperationException {
		for (Object other : new Object[] {null, Map.of("a/Main", LOADERS), Map.of("a.Main", "text".getBytes(StandardCharsets.UTF_8).length)}) {
			set("patchedClasses", other);
			assertThrows(IllegalStateException.class, () -> GameClasses.replace(transformer, jar, name -> false), String.valueOf(other));
			assertThrows(IllegalStateException.class, () -> GameClasses.patchedByLoader(transformer));
		}
	}

	@Test
	void aLoaderThatWouldNotAskTheMapStopsTheLaunch() throws ReflectiveOperationException {
		set("entrypointsLocated", false);
		assertThrows(IllegalStateException.class, () -> GameClasses.replace(transformer, jar, name -> false));
	}
}
