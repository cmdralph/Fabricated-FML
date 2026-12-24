package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.cmdralph.fabricatedfml.core.cache.CacheException;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;
import io.github.cmdralph.fabricatedfml.core.resolve.JarTree;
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
		return "{\"jars\": [" + bundledEntry("lib", artifact, path) + "]}";
	}

	private static String bundledEntry(String group, String artifact, String path) {
		return "{\"identifier\": {\"group\": \"" + group + "\", \"artifact\": \"" + artifact
				+ "\"}, \"version\": {\"range\": \"[1,)\", \"artifactVersion\": \"1.0\"}, \"path\": \"" + path + "\"}";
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

	/** No jar is to blame for a cache that can't be written, so none is left out for it. */
	@Test
	void aCacheThatCantBeWrittenIsNoFaultOfTheJar() throws IOException {
		Path nested = folder.resolve("game/.fabricated-fml/cache/v1/nested");
		Files.delete(nested);
		Files.writeString(nested, "in the way");
		Path jar = jar("outer.jar", mod("outer", "").text(BUNDLE, bundled("inner", "inner.jar")).bytes("inner.jar", mod("inner", "").toBytes()));
		assertThrows(CacheException.class, () -> discovery.add(jar));
		assertEquals(List.of(), discovery.refused());
	}

	@Test
	void anUnsafeJarForThePlatformIsReportedNotPassedOver() throws IOException {
		Path jar = jar("blank.jar", mod("blank", "").bytes("data/blank.nbt", new byte[2 << 20]));
		assertTrue(Discovery.isCandidate(jar, TestPlatform.PLATFORM));
		discovery.add(jar);
		assertEquals(List.of(), ids());
		assertTrue(discovery.refused().get(0).reason().contains("data/blank.nbt"), discovery.refused().get(0).reason());
	}

	@Test
	void aJarForBothSaysWhichModsOfThePlatformItStandsFor() throws IOException {
		Path both = jar("both.jar", mod("my_lib", "").fabricModJson(TestJars.modJson("my-library", "1", "")));
		assertEquals(Map.of("my_lib", "1.0"), Discovery.alsoFor(both, TestPlatform.PLATFORM));
		assertEquals(Map.of(), Discovery.alsoFor(jar("fabric.jar", TestJars.create().fabricModJson(TestJars.modJson("a", "1", ""))), TestPlatform.PLATFORM));
		assertEquals(Map.of(), Discovery.alsoFor(jar("broken.jar", TestJars.create().text(TestPlatform.METADATA, "no [").fabricModJson("{}")), TestPlatform.PLATFORM));
		assertEquals(Map.of(), Discovery.alsoFor(Files.writeString(folder.resolve("text.jar"), "no jar"), TestPlatform.PLATFORM));
	}

	@Test
	void aBundledJarForBothIsAModOfThePlatform() throws IOException {
		byte[] both = mod("inner", "").fabricModJson(TestJars.modJson("inner", "1", "")).toBytes();
		discovery.add(jar("outer.jar", mod("outer", "").text(BUNDLE, bundled("inner", "inner.jar")).bytes("inner.jar", both)));
		assertEquals(List.of("outer", "inner"), ids());
	}

	@Test
	void jarsThatBundleEachOtherOverAndOverAreRefused() throws IOException {
		String entry = bundled("inner", "inner.jar").replaceFirst("^\\{\"jars\": \\[", "").replaceFirst("]}$", "");
		String many = "{\"jars\": [" + String.join(",", Collections.nCopies(100, entry)) + "]}";
		byte[] jar = TestJars.create().text("library", "x").toBytes();
		for (int depth = 0; depth < 3; depth++) jar = TestJars.create().text(BUNDLE, many).bytes("inner.jar", jar).toBytes();
		discovery.add(jar("bomb.jar", mod("bomb", "").text(BUNDLE, many).bytes("inner.jar", jar)));
		assertEquals(List.of(), ids());
		assertTrue(discovery.refused().get(0).reason().contains("more than 1024 jars"), discovery.refused().get(0).reason());
		discovery.add(jar("fine.jar", mod("fine", "").text(BUNDLE, bundled("inner", "inner.jar")).bytes("inner.jar", TestJars.create().text("a", "b").toBytes())));
		assertEquals(List.of("fine"), ids());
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
		List<Discovery.Library> libraries = discovery.libraries(List.of(discovery.mods().get(0).candidate()), broken);
		assertArrayEquals(library, Files.readAllBytes(libraries.get(0).path()));
		assertEquals(discovery.mods().get(0).candidate(), libraries.get(0).parent());
		assertEquals(List.of(), discovery.libraries(List.of(), broken));
		assertEquals(Map.of(), broken);
	}

	/** What the player is told of a config that is left out names the jar, also where a mod bundles the library. */
	@Test
	void aShadowedConfigOfALibraryThatAModBundlesNamesTheJar() throws IOException {
		discovery.add(withConfig("one", "first"));
		discovery.add(withConfig("two", "second"));
		List<Candidate> loaded = discovery.mods().stream().map(ModJar::candidate).toList();
		List<Discovery.Library> libraries = discovery.libraries(loaded, new HashMap<>());
		try (JarPool pool = new JarPool()) {
			OpenJars open = new OpenJars(libraries.stream().map(Discovery.Library::path).toList(), pool);
			Map<Path, List<String>> shadowed = LibraryCheck.registered(libraries, List.of(), open, Set.of(), name -> null).shadowed();
			assertEquals(List.of("two.jar > inner.jar"),
					shadowed.keySet().stream().map(library -> discovery.origin(library, loaded).source()).toList());
		}
	}

	/** A mod that bundles a library with a mixin config of this package. */
	private Path withConfig(String id, String mixinPackage) throws IOException {
		byte[] library = TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMixinConfigs: shared.mixins.json\r\n\r\n")
				.text("shared.mixins.json", "{\"package\": \"" + mixinPackage + "\"}").toBytes();
		return jar(id + ".jar", mod(id, "").text(BUNDLE, bundled(id + "-code", "inner.jar")).bytes("inner.jar", library));
	}

	/** A mod may keep what changes classes in a library of its own. */
	@Test
	void aModThatBundlesWhatIsNotSupportedIsUnsupported() throws IOException {
		byte[] library = TestJars.create().text("META-INF/services/api.Processor", "x").toBytes();
		discovery.add(jar("outer.jar", mod("outer", "").text(BUNDLE, bundled("inner", "inner.jar")).bytes("inner.jar", library)));
		discovery.add(jar("other.jar", mod("other", "")));
		assertEquals(List.of("other"), ids());
		assertEquals(List.of("its bundled jar inner.jar can't be used: it changes classes itself"), List.copyOf(discovery.unsupported().values()));
	}

	/** One that brings no mod language: {@link ModLanguagesTest} has those that do. */
	@Test
	void aLibraryForThePlatformIsNotPassedOverInSilence() throws IOException {
		byte[] library = TestJars.create().text("META-INF/services/api.Processor", "x").toBytes();
		String kind = "Manifest-Version: 1.0\nFMLModType: LIBRARY\n\n";
		Path plain = jar("plain.jar", TestJars.create().text("META-INF/MANIFEST.MF", kind));
		Path language = jar("language.jar", TestJars.create().text("META-INF/MANIFEST.MF", kind).text(BUNDLE, bundled("inner", "inner.jar")).bytes("inner.jar", library));
		Path service = jar("service.jar", TestJars.create().text("META-INF/services/api.Processor", "x"));
		Path other = jar("other.jar", TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n\n"));
		Path both = jar("both.jar", TestJars.create().text("META-INF/MANIFEST.MF", kind).text("fabric.mod.json", "{}"));
		assertEquals(List.of(true, true, true, false, false),
				Stream.of(plain, language, service, other, both).map(jar -> Discovery.isCandidate(jar, TestPlatform.PLATFORM)).toList());
		Stream.of(plain, language, service).forEach(discovery::add);
		assertEquals(List.of(), ids());
		assertEquals(List.of("the jar can't be used: it is a library and no mod, which isn't supported yet",
				"the jar can't be used: its bundled jar inner.jar can't be used: it changes classes itself",
				"the jar can't be used: it changes classes itself"), discovery.refused().stream().map(Discovery.Refused::reason).toList());
		assertEquals(List.of(), discovery.libraries(List.of(), new HashMap<>()));
	}

	@Test
	void aLibraryThatIsThereAnywayIsLeftOut() throws IOException {
		discovery.add(jar("outer.jar", mod("outer", "").text(BUNDLE, bundled("supplied", "s.jar")).bytes("s.jar", TestJars.create().text("a", "b").toBytes())));
		assertEquals(List.of(), discovery.libraries(List.of(discovery.mods().get(0).candidate()), new HashMap<>()));
	}

	/** A platform's table keeps no order, and the reason must not change from one launch to the next. */
	@Test
	void ofSeveralUnsupportedFilesTheFirstByNameIsTheReason() throws IOException {
		Map<String, String> unsupported = new HashMap<>();
		for (char name = 'a'; name <= 'h'; name++) unsupported.put("no/" + name, "reason " + name);
		Platform platform = TestPlatform.PLATFORM;
		Platform strict = new Platform(platform.id(), platform.name(), platform.version(), platform.minecraft(), platform.namespace(),
				platform.metadataPath(), platform.loaders(), platform.mixinLevels(), platform.defaultMixin(), platform.modMarkers(),
				platform.hookMarkers(), platform.tweakable(), platform.clientPackages(), platform.suppliedLibraries(), unsupported, platform.languageService(), platform.languageBase(),
				platform.versionLookup(), platform.redirects(), platform.typeChecks());
		TestJars jar = mod("strict", "");
		unsupported.keySet().forEach(name -> jar.text(name, "x"));
		Discovery found = new Discovery(strict, new TranslationCache(folder.resolve("strict"), true, true));
		found.add(jar("strict.jar", jar));
		assertEquals(List.of("reason a"), List.copyOf(found.unsupported().values()));
	}

	@Test
	void whatCantWorkIsRefusedWithTheReason() throws IOException {
		discovery.add(jar("processor.jar", mod("processor", "").text("META-INF/services/api.Processor", "x")));
		discovery.add(jar("toml.jar", TestJars.create().text(TestPlatform.METADATA, "not toml [")));
		discovery.add(jar("evil.jar", mod("evil", "").text("../../evil", "x")));
		discovery.add(jar("missing.jar", mod("missing", "").text(BUNDLE, bundled("inner", "nowhere.jar"))));
		assertEquals(List.of("toml.jar", "evil.jar", "missing.jar"), discovery.refused().stream().map(Discovery.Refused::file).toList());
		assertEquals(List.of(0, 0, 1), discovery.refused().stream().map(refused -> refused.known().size()).toList());
		assertEquals(List.of("processor.jar"), discovery.unsupported().keySet().stream().map(Candidate::source).toList());
		assertEquals(List.of("it changes classes itself"), List.copyOf(discovery.unsupported().values()));
		assertTrue(discovery.refused().get(2).reason().contains("nowhere.jar"), discovery.refused().get(2).reason());
		assertEquals(List.of(), ids());
		assertFalse(Files.exists(folder.resolve("evil")));
	}

	private static List<String> listed(List<JarTree> files) {
		return files.stream().map(JarTree::id).toList();
	}

	/** The platform counts a library in the mods folder, with what it bundles, when it orders the mods. */
	@Test
	void librariesInTheModsFolderAreKeptForTheOrderEvenWhereTheyCantBeUsed() throws IOException {
		byte[] inner = TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nAutomatic-Module-Name: inner\n\n").toBytes();
		discovery.add(jar("plain-1.0.jar", TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nFMLModType: GAMELIBRARY\n\n")
				.text(BUNDLE, bundled("inner", "inner.jar")).bytes("inner.jar", inner)));
		discovery.add(jar("unnamed.jar", TestJars.create().text("META-INF/services/" + TestPlatform.PLATFORM.languageService(), "no.Such\n")));
		assertEquals(2, discovery.refused().size());
		// Without a kind the platform reads no jar that describes no mods.
		assertEquals(List.of("plain"), listed(discovery.files()));
		assertEquals(List.of("inner"), listed(discovery.files().get(0).bundled().stream().map(JarTree.Bundled::jar).toList()));
	}

	@ParameterizedTest
	@CsvSource({"MOD, 1", "LIBRARY, 1", "GAMELIBRARY, 1", "LANGPROVIDER, 0"})
	void onlyALibraryOfAKindThatThePlatformKnowsIsKept(String kind, int kept) throws IOException {
		discovery.add(jar("lib.jar", TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nFMLModType: " + kind + "\n\n")));
		assertEquals(1, discovery.refused().size());
		assertEquals(kept, discovery.files().size());
	}

	@Test
	void whatIsBundledIsListedWhetherItIsUsedOrNot() throws IOException {
		String two = "{\"jars\": [" + bundledEntry("lib", "supplied", "supplied.jar") + ", " + bundledEntry("g", "broken", "broken.jar") + "]}";
		byte[] supplied = TestJars.create().text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nAutomatic-Module-Name: supplied\n\n").toBytes();
		// A mod that can't be used, and one that it bundles.
		byte[] broken = mod("broken", "").text("META-INF/services/api.Processor", "a.B").text(BUNDLE, bundled("deep", "deep.jar"))
				.bytes("deep.jar", mod("deep", "").toBytes()).toBytes();
		discovery.add(jar("outer.jar", mod("outer", "").text(BUNDLE, two).bytes("supplied.jar", supplied).bytes("broken.jar", broken)));
		assertEquals(List.of("outer"), ids());
		assertEquals(List.of(), discovery.libraries(discovery.mods().stream().map(ModJar::candidate).toList(), new HashMap<>()));
		List<JarTree> inside = discovery.mods().get(0).candidate().tree().bundled().stream().map(JarTree.Bundled::jar).toList();
		assertEquals(List.of("supplied", "broken"), listed(inside));
		assertEquals(List.of("deep"), listed(inside.get(1).bundled().stream().map(JarTree.Bundled::jar).toList()));
	}

	@Test
	void aJarForBothIsListedWithItsModsAndWhatItBundles() throws IOException {
		discovery.addAlongside(jar("fabric.jar", TestJars.create().fabricModJson(TestJars.modJson("a", "1", ""))));
		discovery.addAlongside(jar("broken.jar", TestJars.create().text(TestPlatform.METADATA, "no [").fabricModJson("{}")));
		assertEquals(List.of(), discovery.files());
		discovery.addAlongside(jar("both.jar", mod("both", "").fabricModJson(TestJars.modJson("both", "1", ""))
				.text(BUNDLE, bundled("inner", "inner.jar")).bytes("inner.jar", mod("inner", "").toBytes())));
		assertEquals(List.of("both"), listed(discovery.files()));
		assertEquals(List.of("inner"), listed(discovery.files().get(0).bundled().stream().map(JarTree.Bundled::jar).toList()));
		assertEquals(List.of(), discovery.mods());
		assertEquals(List.of(), discovery.refused());
	}
}
