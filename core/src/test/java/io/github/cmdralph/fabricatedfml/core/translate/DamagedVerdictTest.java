package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.testutil.CacheDamage;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Nothing is said against a mod, or kept of it, from a copy in the cache that got damaged behind its remembered hash. */
class DamagedVerdictTest extends SettlingCase {
	private static final String CONFIG = "inner.mixins.json";
	private static final String MIXIN = "inner/mixin/LevelMixin";

	private static TestJars inner(boolean withConfig) {
		TestJars jar = TranslationFixture.mod("inner", "[[mixins]]\nconfig = \"" + CONFIG + "\"\n",
				TranslationFixture.type("inner/Main", "java/lang/Object", "Lapi/Mod;", writer -> { }),
				TranslationFixture.mixinAdding(MIXIN, "game/Level", "inner$added"));
		return withConfig ? jar.text(CONFIG, "{\"required\": true, \"package\": \"inner.mixin\", \"mixins\": [\"LevelMixin\"]}") : jar;
	}

	private static TestJars outer(byte[] inner) {
		return TranslationFixture.mod("outer", "", TranslationFixture.type("outer/Main", "java/lang/Object", "Lapi/Mod;", writer -> { }))
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("inner", "1", "META-INF/jarjar/inner.jar"))
				.bytes("META-INF/jarjar/inner.jar", inner);
	}

	private Settling.Outcome launch(TestJars outer) throws Exception {
		start();
		add("outer", outer);
		Settling.Outcome outcome = settle();
		cache.finish(5);
		return outcome;
	}

	private Path innerCopy() {
		return discovery.mods().get(1).path();
	}

	/** As after an update of the game or of Fabricated-FML: all mods are translated again. */
	private void forgetTranslations() throws IOException {
		try (Stream<Path> all = Files.walk(cache.root().resolve("entries"))) {
			for (Path file : all.sorted(Comparator.reverseOrder()).toList()) {
				if (!file.equals(cache.root().resolve("entries"))) Files.delete(file);
			}
		}
	}

	private void healthyWithDamaged(String entry) throws Exception {
		byte[] inner = inner(true).toBytes();
		TestJars outer = outer(inner);
		assertEquals(List.of("inner", "outer"), loaded(launch(outer)));
		Path copy = innerCopy();
		forgetTranslations();
		CacheDamage.keepingTheStamp(cache.root(), copy, DamagedCopyTest.zeroed(inner, entry));

		Settling.Outcome next = launch(outer);
		assertEquals(Map.of(), disabled(next));
		assertEquals(List.of("inner", "outer"), loaded(next));
		assertArrayEquals(inner, Files.readAllBytes(copy), "made again");
		// What was kept is of the copy as it should be.
		assertEquals(List.of("inner", "outer"), loaded(launch(outer)));
	}

	@Test
	void aDamagedMixinConfigIsNotHeldAgainstTheMod() throws Exception {
		healthyWithDamaged(CONFIG);
	}

	@Test
	void aDamagedMixinClassIsNotHeldAgainstTheMod() throws Exception {
		healthyWithDamaged(MIXIN + ".class");
	}

	/** The mod loads either way, but the game would be given the damaged class. */
	@Test
	void aCopyWithAClassThatCantBeReadIsMadeAgain() throws Exception {
		healthyWithDamaged("inner/Main.class");
	}

	/** Between the look at it and the checks. What they find would be kept under the hash the copy had. */
	@Test
	void aLibraryDamagedAfterItWasFoundLeavesNothingBehind() throws Exception {
		byte[] library = TestJars.create().bytes("lib/Base.class", TranslationFixture.type("lib/Base", null,
				writer -> constructor(writer, "java/lang/Object"))).toBytes();
		TestJars outer = extending("outer", "lib/Base").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("code", "1", "code.jar"))
				.bytes("code.jar", library);
		start();
		add("outer", outer);
		Path copy = discovery.libraries(discovery.mods().stream().map(ModJar::candidate).toList(), new HashMap<>()).get(0).path();
		Files.write(copy, DamagedCopyTest.zeroed(library, "lib/Base.class"));
		assertEquals(List.of(), loaded(settle()));
		cache.finish(5);
		assertEquals(List.of("outer"), loaded(launch(outer)));
		assertArrayEquals(library, Files.readAllBytes(copy), "made again");
	}

	@Test
	void aBundledModThatIsBrokenInItselfIsStillBlamedOnce() throws Exception {
		TestJars outer = outer(inner(false).toBytes());
		for (int launch = 0; launch < 2; launch++) {
			Settling.Outcome outcome = launch(outer);
			assertEquals(List.of("outer"), loaded(outcome));
			assertTrue(disabled(outcome).get("inner").contains("the mixin config is not in the jar"), disabled(outcome).toString());
		}
	}

	/** The mod is looked at first, and its copy can only be made from a sound copy of the library that bundles it. */
	@Test
	void aDamagedCopyInsideADamagedCopyIsMadeAgain() throws Exception {
		byte[] inner = inner(true).toBytes();
		byte[] library = TestJars.create().bytes("lib/A.class", TestJars.emptyClass("lib/A", "java/lang/Object"))
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("inner", "1", "META-INF/jarjar/inner.jar"))
				.bytes("META-INF/jarjar/inner.jar", inner).toBytes();
		TestJars outer = TranslationFixture.mod("outer", "", TranslationFixture.type("outer/Main", "java/lang/Object", "Lapi/Mod;", writer -> { }))
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("library", "1", "META-INF/jarjar/library.jar"))
				.bytes("META-INF/jarjar/library.jar", library);
		assertEquals(List.of("inner", "outer"), loaded(launch(outer)));
		Path copy = innerCopy();
		Path bundling = discovery.libraries(discovery.mods().stream().map(ModJar::candidate).toList(), new HashMap<>()).get(0).path();
		forgetTranslations();
		CacheDamage.keepingTheStamp(cache.root(), copy, DamagedCopyTest.zeroed(inner, CONFIG));
		// Its list of files stays, and the jar it bundles can't be read.
		CacheDamage.keepingTheStamp(cache.root(), bundling, DamagedCopyTest.zeroed(library, "META-INF/jarjar/inner.jar"));

		Settling.Outcome next = launch(outer);
		assertEquals(Map.of(), disabled(next));
		assertArrayEquals(inner, Files.readAllBytes(copy), "made again");
		assertArrayEquals(library, Files.readAllBytes(bundling), "made again");
	}
}
