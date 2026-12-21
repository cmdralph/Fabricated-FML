package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class DiscoveryTest {
	private static final String BUNDLE = "META-INF/jarjar/metadata.json";

	@TempDir
	Path folder;
	private Discovery discovery;

	@BeforeEach
	void start() throws IOException {
		discovery = new Discovery(TestPlatform.PLATFORM, new TranslationCache(folder.resolve("game"), true, true));
	}

	private static TestJars mod(String id, String more) {
		return TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml(id, more));
	}

	private static String bundled(String artifact, String path) {
		return "{\"jars\": [{\"identifier\": {\"group\": \"lib\", \"artifact\": \"" + artifact
				+ "\"}, \"version\": {\"range\": \"[1,)\", \"artifactVersion\": \"1.0\"}, \"path\": \"" + path + "\"}]}";
	}

	private Path jar(String name, TestJars jar) throws IOException {
		return jar.write(folder.resolve(name));
	}

	private List<String> ids() {
		return discovery.mods().stream().map(mod -> mod.file().first().id()).toList();
	}

	@Test
	void onlyJarsForThePlatformAloneAreCandidates() throws IOException {
		assertTrue(Discovery.isCandidate(jar("a.jar", mod("a", "")), TestPlatform.PLATFORM));
		assertFalse(Discovery.isCandidate(jar("both.jar", mod("b", "").fabricModJson(TestJars.modJson("b", "1", ""))), TestPlatform.PLATFORM));
		assertFalse(Discovery.isCandidate(jar("other.jar", TestJars.create().text("x", "y")), TestPlatform.PLATFORM));
		assertFalse(Discovery.isCandidate(Files.writeString(folder.resolve("text.jar"), "no jar"), TestPlatform.PLATFORM));
	}

	@Test
	void modsInAJarAreFoundAndTheJarStaysAsItWas() throws IOException {
		Path outer = jar("outer.jar", mod("outer", "").text(BUNDLE, bundled("inner", "META-INF/jarjar/inner.jar"))
				.bytes("META-INF/jarjar/inner.jar", mod("inner", "").toBytes()));
		byte[] before = Files.readAllBytes(outer);
		discovery.add(outer);
		assertEquals(List.of("outer", "inner"), ids());
		assertEquals("outer.jar > inner.jar", discovery.mods().get(1).candidate().source());
		assertTrue(discovery.mods().get(1).candidate().nested());
		assertArrayEquals(before, Files.readAllBytes(outer));
	}

	@Test
	void aBundledLibraryGoesWithItsMod() throws IOException {
		byte[] library = TestJars.create().text("library", "x").toBytes();
		discovery.add(jar("outer.jar", mod("outer", "").text(BUNDLE, bundled("inner", "inner.jar")).bytes("inner.jar", library)));
		assertEquals(List.of("outer"), ids());
		Map<Candidate, String> broken = new HashMap<>();
		List<Path> libraries = discovery.libraries(List.of(discovery.mods().get(0).candidate()), broken);
		assertArrayEquals(library, Files.readAllBytes(libraries.get(0)));
		assertEquals(List.of(), discovery.libraries(List.of(), broken));
		assertEquals(Map.of(), broken);
	}

	@Test
	void aLibraryThatIsThereAnywayIsLeftOut() throws IOException {
		discovery.add(jar("outer.jar", mod("outer", "").text(BUNDLE, bundled("supplied", "s.jar")).bytes("s.jar", TestJars.create().text("a", "b").toBytes())));
		assertEquals(List.of(), discovery.libraries(List.of(discovery.mods().get(0).candidate()), new HashMap<>()));
	}

	@Test
	void whatCantWorkIsRefusedWithTheReason() throws IOException {
		discovery.add(jar("processor.jar", mod("processor", "").text("META-INF/services/api.Processor", "x")));
		discovery.add(jar("toml.jar", TestJars.create().text(TestPlatform.METADATA, "not toml [")));
		discovery.add(jar("evil.jar", mod("evil", "").text("../../evil", "x")));
		discovery.add(jar("missing.jar", mod("missing", "").text(BUNDLE, bundled("inner", "nowhere.jar"))));
		assertEquals(List.of("processor.jar", "toml.jar", "evil.jar", "missing.jar"), discovery.refused().stream().map(Discovery.Refused::file).toList());
		assertEquals("it changes classes itself", discovery.refused().get(0).reason());
		assertTrue(discovery.refused().get(3).reason().contains("nowhere.jar"), discovery.refused().get(3).reason());
		assertEquals(List.of(), ids());
		assertFalse(Files.exists(folder.resolve("evil")));
	}
}
