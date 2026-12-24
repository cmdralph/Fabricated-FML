package io.github.cmdralph.fabricatedfml.tools.games;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Loader's remapper isn't among the tools' dependencies: what it writes is compared with a run's in the build's proof. */
class LoaderRemapTest {
	@TempDir
	Path folder;

	@Test
	void aClassPathWithoutLoaderIsRefusedAndNothingIsWritten() throws IOException {
		assertThrows(GameException.class, () -> new LoaderRemap(List.of(folder.resolve("missing.jar"))));
		Path jar = Built.jar(folder.resolve("other.jar"), Built.files("a/A.class", Built.type("a/A")));
		try (LoaderRemap remap = new LoaderRemap(List.of(jar))) {
			Path out = folder.resolve("out.jar");
			GameException refusal = assertThrows(GameException.class, () -> remap.remap(jar, jar, out));
			assertTrue(refusal.getMessage().contains("Fabric Loader's remapper failed"), refusal.getMessage());
			assertFalse(Files.exists(out));
		}
		try (var left = Files.list(folder)) {
			assertTrue(left.allMatch(file -> file.equals(jar)));
		}
	}
}
