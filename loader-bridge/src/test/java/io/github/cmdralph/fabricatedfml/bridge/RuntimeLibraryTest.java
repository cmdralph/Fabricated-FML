package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.enums.EnumEntry;
import io.github.cmdralph.fabricatedfml.core.enums.EnumPlan;

class RuntimeLibraryTest {
	@TempDir
	Path folder;

	@Test
	void handsOverTheLibraryAloneWhenNoModAddsAConstant() throws Exception {
		Path runtime = folder.resolve("runtime.jar");
		RuntimeLibrary library = RuntimeLibrary.of(runtime, List.of(), new TranslationCache(folder, true, true));
		assertEquals(List.of(runtime), library.jars());
		assertEquals(Map.of(), EnumPlan.read(library.enumPlan()));
	}

	@Test
	void putsTheMixinsBesideTheLibraryAndKeepsThePlanOffTheClassPath() throws Exception {
		Path runtime = folder.resolve("runtime.jar");
		EnumEntry entry = new EnumEntry("alpha", "g/Kind", "ALPHA_A", "()V", new EnumEntry.Values(List.of()));
		RuntimeLibrary library = RuntimeLibrary.of(runtime, List.of(entry), new TranslationCache(folder, true, true));
		assertEquals(2, library.jars().size());
		assertEquals(runtime, library.jars().get(0));
		EnumPlan.Target target = EnumPlan.read(library.enumPlan()).get("g/Kind");
		assertEquals(List.of(entry), target.entries());
		try (ZipFile jar = new ZipFile(library.jars().get(1).toFile())) {
			assertNotNull(jar.getEntry(EnumPlan.PACKAGE + target.mixin() + ".class"));
			assertEquals(List.of(EnumPlan.PACKAGE + target.mixin() + ".class"),
					jar.stream().filter(file -> !file.isDirectory()).map(ZipEntry::getName).toList());
		}
	}

	@Test
	void failsWhenTheMixinsCannotBeStored() throws IOException {
		Path file = Files.createFile(folder.resolve("taken"));
		EnumEntry entry = new EnumEntry("alpha", "g/Kind", "ALPHA_A", "()V", new EnumEntry.Values(List.of()));
		assertThrows(IOException.class, () -> RuntimeLibrary.of(folder.resolve("runtime.jar"), List.of(entry), new TranslationCache(file, true, true)));
	}
}
