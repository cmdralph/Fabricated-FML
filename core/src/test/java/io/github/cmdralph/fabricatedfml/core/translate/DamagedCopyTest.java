package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.testutil.CacheDamage;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** A copy in the cache that got damaged behind its remembered hash is made again, and no mod is left out for it. */
class DamagedCopyTest {
	private static final String BUNDLE = "META-INF/jarjar/metadata.json";

	@TempDir
	Path folder;

	private TranslationCache cache() throws IOException {
		return new TranslationCache(folder.resolve("game"), true, true);
	}

	private static TestJars mod(String id) {
		return TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml(id, ""));
	}

	private Path outer(byte[] inner) throws IOException {
		String bundled = "{\"jars\": [{\"identifier\": {\"group\": \"lib\", \"artifact\": \"inner\"}, \"version\": {\"range\": \"[1,)\","
				+ " \"artifactVersion\": \"1.0\"}, \"path\": \"inner.jar\"}]}";
		return mod("outer").text(BUNDLE, bundled).bytes("inner.jar", inner).write(folder.resolve("outer.jar"));
	}

	private static Discovery launch(TranslationCache cache, Path jar) {
		Discovery discovery = new Discovery(TestPlatform.PLATFORM, cache);
		discovery.add(jar);
		return discovery;
	}

	private static List<String> ids(Discovery discovery) {
		return discovery.mods().stream().map(mod -> mod.file().first().id()).toList();
	}

	private void isMadeAgain(byte[] inner, byte[] damaged) throws IOException {
		Path outer = outer(inner);
		TranslationCache first = cache();
		Path stored = launch(first, outer).mods().get(1).path();
		first.finish(5);
		CacheDamage.keepingTheStamp(first.root(), stored, damaged);

		Discovery next = launch(cache(), outer);
		assertEquals(List.of(), next.refused());
		assertEquals(List.of("outer", "inner"), ids(next));
		assertArrayEquals(inner, Files.readAllBytes(stored));
	}

	@Test
	void aBundledCopyThatCantBeOpenedIsWrittenAgain() throws IOException {
		isMadeAgain(mod("inner").toBytes(), new byte[] {1});
	}

	@Test
	void aBundledCopyThatOpensButCantBeReadIsWrittenAgain() throws IOException {
		byte[] inner = mod("inner").toBytes();
		byte[] damaged = inner.clone();
		// The first byte of the first entry's compressed data, behind a local header of 30 bytes and the name.
		damaged[30 + TestPlatform.METADATA.length()] = 7;
		isMadeAgain(inner, damaged);
	}

	/** The jar with the data of one entry zeroed: it still opens, but that entry can't be read. */
	static byte[] zeroed(byte[] jar, String name) {
		byte[] bytes = name.getBytes(StandardCharsets.UTF_8);
		for (int header = 0; header + 30 + bytes.length < jar.length; header++) {
			// A local header: its signature, and the name behind the 30 bytes of fixed length.
			if (jar[header] != 'P' || jar[header + 1] != 'K' || jar[header + 2] != 3 || jar[header + 3] != 4
					|| !Arrays.equals(jar, header + 30, header + 30 + bytes.length, bytes, 0, bytes.length)) continue;
			byte[] damaged = jar.clone();
			Arrays.fill(damaged, header + 30 + bytes.length, header + 30 + bytes.length + 20, (byte) 0);
			return damaged;
		}
		throw new IllegalArgumentException("no entry " + name);
	}

	/** What a jar brings that the platform wouldn't take is reported for the mod, which may be the copy's fault too. */
	@Test
	void aBundledCopyThatLooksUnsupportedIsWrittenAgain() throws IOException {
		byte[] language = ModLanguagesTest.library("kotlin", "6").toBytes();
		Path outer = outer(language);
		TranslationCache first = cache();
		Discovery found = launch(first, outer);
		Path stored = found.languages(List.of(found.mods().get(0).candidate())).get(0).jar();
		first.finish(5);
		CacheDamage.keepingTheStamp(first.root(), stored, zeroed(language, "lang/Loader.class"));

		Discovery next = launch(cache(), outer);
		assertEquals(Map.of(), next.unsupported());
		assertEquals(List.of("outer"), ids(next));
		assertArrayEquals(language, Files.readAllBytes(stored));
	}

	@Test
	void aCopyOfALibraryInTheModsFolderIsWrittenAgainToo() throws IOException {
		Path language = ModLanguagesTest.library("kotlin", "6").write(folder.resolve("language.jar"));
		TranslationCache first = cache();
		Path stored = launch(first, language).languages(List.of()).get(0).jar();
		first.finish(5);
		CacheDamage.keepingTheStamp(first.root(), stored, new byte[] {1});

		TranslationCache next = cache();
		assertEquals(stored, launch(next, language).languages(List.of()).get(0).jar());
		assertArrayEquals(Files.readAllBytes(language), Files.readAllBytes(stored));
	}


	@Test
	void aBundledJarThatIsBrokenInItselfIsStillBlamedOnce() throws IOException {
		Path outer = outer(new byte[] {1, 2, 3});
		for (int launch = 0; launch < 2; launch++) {
			TranslationCache cache = cache();
			Discovery discovery = launch(cache, outer);
			assertEquals(List.of(), ids(discovery));
			assertEquals(1, discovery.refused().size(), discovery.refused().toString());
			assertTrue(discovery.refused().get(0).reason().contains("Not a valid zip"), discovery.refused().get(0).reason());
			cache.finish(5);
		}
	}
}
