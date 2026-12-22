package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackagesTest {
	@TempDir
	Path folder;

	@Test
	void aPackageCountsWithAllAboveIt() {
		Packages packages = new Packages("game"::equals, () -> Stream.of(Set.of("a/b/C", "a/b/c/D", "Alone"), Set.of("x/Y")));
		for (String known : List.of("a", "a.b", "a.b.c", "x", "game")) assertTrue(packages.test(known), known);
		for (String unknown : List.of("a.b.C", "a.bc", "Alone", "b", "a/b", "")) assertFalse(packages.test(unknown), unknown);
	}

	@Test
	void theGamesPackagesAreFoundInItsJarWhateverIsAsked() throws IOException {
		try (FileSystem jar = FileSystems.newFileSystem(URI.create("jar:" + folder.resolve("game.jar").toUri()), Map.of("create", "true"))) {
			Path root = jar.getPath("/");
			Files.createDirectories(root.resolve("net/minecraft/world"));
			assertTrue(LoaderBridge.hasPackage(List.of(root), "net.minecraft"));
			for (String odd : List.of("net.mine", "net/minecraft", "..", "/", "net..minecraft", "\0", "a:b", " ", "net.minecraft\n", "x\ud800", "\udc00y", "x".repeat(100_000))) {
				assertFalse(LoaderBridge.hasPackage(List.of(root), odd));
				assertNull(LoaderBridge.roots(List.of(root)).read(odd));
			}
		}
	}
}
