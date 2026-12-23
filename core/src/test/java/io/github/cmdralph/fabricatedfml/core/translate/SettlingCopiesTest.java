package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Folders with several versions of a mod: the newest that works is used, and what a copy needs decides only while it is there. */
class SettlingCopiesTest extends SettlingFolders {
	@Test
	void anOlderCopyLoadsWhereTheNewerNeedsABrokenMod() throws Exception {
		add("app-1.jar", mod("app", "1", ""));
		add("app-2.jar", mod("app", "2", needs("app", "lib", "")));
		add("lib.jar", broken(mod("lib", "1", ""), "lib"));
		assertEquals(List.of("app-1.jar"), settle());
		assertTrue(reason("app-2.jar").contains("needs lib, which is disabled: "), reason("app-2.jar"));
	}

	@Test
	void aNewerCopyIsUsedWithTheLibraryThatWorks() throws Exception {
		add("app-1.jar", mod("app", "1", ""));
		add("app-2.jar", mod("app", "2", needs("app", "lib", "")));
		add("lib-1.jar", mod("lib", "1", needs("lib", "app", "type = \"incompatible\"\nversionRange = \"[1,2)\"")));
		add("lib-2.jar", mod("lib", "2", needs("lib", "gone", "")));
		assertEquals(List.of("app-2.jar", "lib-1.jar"), settle());
	}

	/** Neither of the newer copies can go first. */
	@Test
	void newerCopiesThatNeedOneAnotherAreDroppedTogether() throws Exception {
		add("app-1.jar", mod("app", "1", ""));
		add("app-2.jar", mod("app", "2", needs("app", "lib", "")));
		add("lib-1.jar", mod("lib", "1", ""));
		add("lib-2.jar", mod("lib", "2", needs("lib", "app", "") + needs("lib", "gone", "")));
		assertEquals(List.of("app-2.jar", "lib-1.jar"), settle());
	}

	/** Each of the newer ones may do with the older copy of what it needs, until it turns out not to. */
	@Test
	void aJarKeepsItsOwnModWhenManyOfItsLibrariesGiveWay() throws Exception {
		TestJars[] older = new TestJars[6];
		TestJars[] newer = new TestJars[6];
		for (int i = 0; i < 6; i++) {
			older[i] = mod("part" + i, "1", "");
			newer[i] = mod("part" + i, "2", i == 0 ? needs("part0", "gone", "") : needs("part" + i, "part" + (i - 1), "versionRange = \"[2,)\""));
		}
		add("first.jar", holding(mod("first", "1", ""), older));
		add("second.jar", holding(mod("second", "1", needs("second", "part5", "")), newer));
		List<String> loaded = settle();
		assertTrue(loaded.contains("second.jar"), () -> reason("second.jar"));
		assertEquals(8, loaded.size(), loaded.toString());
	}

	/** Each round looks through all mods, and a jar may bundle a thousand. */
	@Test
	void manyCopiesThatGiveWayOneAfterTheOtherGoAtOnceInTheEnd() throws Exception {
		int count = 500;
		TestJars[] older = new TestJars[count];
		TestJars[] newer = new TestJars[count];
		for (int i = 0; i < count; i++) {
			older[i] = mod("part" + i, "1", "");
			newer[i] = mod("part" + i, "2", i == 0 ? needs("part0", "gone", "") : needs("part" + i, "part" + (i - 1), "versionRange = \"[2,)\""));
		}
		add("first.jar", holding(mod("first", "1", ""), older));
		add("second.jar", holding(mod("second", "1", ""), newer));
		List<String> loaded = assertTimeoutPreemptively(Duration.ofSeconds(60), () -> settle());
		assertTrue(loaded.containsAll(List.of("first.jar", "first.jar > mod499.jar", "second.jar")), loaded.toString());
	}

	/** Two copies need one another and something that isn't there. The app only needs one of them, and another copy will do. */
	@Test
	void whatNeedsOneOfTwoThatNeedEachOtherIsNotDroppedWithThem() throws Exception {
		add("bundle.jar", holding(mod("lib", "1", needs("lib", "part", "")), mod("part", "1", needs("part", "lib", "") + needs("part", "gone", "")),
				mod("app", "3", needs("app", "part", ""))));
		add("other.jar", holding(mod("other", "1", ""), mod("app", "1", "")));
		add("same-lib.jar", mod("lib", "1", ""));
		add("same-part.jar", holding(mod("app", "1", needs("app", "gone", "")), mod("part", "1", "")));
		assertEquals(List.of("bundle.jar > mod1.jar", "other.jar", "same-lib.jar", "same-part.jar > mod0.jar"), settle());
	}

	/** By Maven its version is newer than the newer of the two others, and older than the older one. */
	@Test
	void aJarThatCannotLoadDoesNotDecideWhichCopyIsNewer() throws Exception {
		add("evil.jar", mod("lib", "01.a.", needs("lib", "gone", "")));
		add("lib-1.jar", mod("lib", "1.0-beta", ""));
		add("lib-2.jar", mod("lib", "1.0", ""));
		add("user.jar", mod("user", "1", needs("user", "lib", "versionRange = \"[1.0,)\"")));
		assertEquals(List.of("lib-2.jar", "user.jar"), settle());
	}

	@Test
	void aLibraryVersionThatOnlyABrokenModWantsDecidesNothing() throws Exception {
		for (String evil : List.of("aaa.jar", "zzz.jar")) {
			jars.clear();
			add("good.jar", bringing(mod("good", "1", ""), "1", "[1,2)"));
			add("other.jar", bringing(mod("other", "1", ""), "3", "[1,)"));
			add(evil, bringing(broken(mod("evil", "1", ""), "evil"), "3", "[3,)"));
			assertEquals(List.of("good.jar", "other.jar"), settle(), evil);
		}
	}

	@Test
	void aModInAJarThatGaveWayIsNotCalledMissing() throws Exception {
		add("user.jar", mod("user", "1", needs("user", "extra", "")));
		add("old.jar", TestJars.create().text(TestPlatform.METADATA, TestPlatform.toml("lib", "") + "\n[[mods]]\nmodId = \"extra\"\n"));
		add("new.jar", mod("lib", "2", ""));
		assertEquals(List.of("new.jar"), settle());
		assertEquals("user needs extra, which is disabled: new.jar is used instead of old.jar", reason("user.jar"));
	}

	/** Either could take the place of the other for ever. */
	@Test
	void oneModInPlaceOfAnotherIsNoGain() throws Exception {
		add("app.jar", mod("app", "1", needs("app", "lib", "")));
		add("both.jar", mod("extra", "1", "[[mods]]\nmodId = \"lib\"\nversion = \"1\"\n"));
		add("extra.jar", mod("extra", "3", cantBeUsedWith("extra", "lib")));
		add("lib.jar", mod("lib", "1", ""));
		assertEquals(2, settle().size());
	}

	/** By Maven each of these versions is newer than the one before it, all around. */
	@ParameterizedTest
	@ValueSource(strings = { "1--rc 1 1ax26final", "1ax26final 1--rc 1 1ax26final", "1.x-26.3 1.0-beta 1.0 1.0", "1.a. 1.0-beta 1 1" })
	void versionsThatAreNewerInACircleComeToAnEnd(String versions) throws Exception {
		List<String> all = List.of(versions.split(" "));
		for (int i = 0; i < all.size(); i++) add(i + ".jar", mod("lib", all.get(i), ""));
		add("good.jar", mod("good", "1", ""));
		List<String> loaded = settle();
		assertEquals(2, loaded.size());
		assertTrue(loaded.contains("good.jar"));
		String warnings = String.join("\n", outcome.resolution().warnings());
		for (int i = 0; i < all.size(); i++) {
			assertTrue(loaded.contains(i + ".jar") || warnings.contains(i + ".jar (" + all.get(i) + ") is ignored"), i + ": " + warnings);
		}
	}

	/** Each brings its copy of the same mod. */
	@ParameterizedTest
	@ValueSource(strings = { "1.x-26.3 1.0-beta 1.0 1.0", "1.a. 1.0-beta 1 1" })
	void bundledVersionsThatAreNewerInACircleComeToAnEnd(String versions) throws Exception {
		List<String> all = List.of(versions.split(" "));
		for (int i = 0; i < all.size(); i++) {
			String id = "m" + i;
			add(id + ".jar", mod(id, "1", "").text("META-INF/jarjar/metadata.json", TranslationFixture.bundle(id, "1", "lib.jar"))
					.bytes("lib.jar", mod("lib", all.get(i), "").toBytes()));
		}
		assertEquals(5, settle().size());
	}

	/** What it bundles would be used in its own place, but needs another version of a mod that is there. */
	@Test
	void aJarIsTriedWithoutTheCopyThatCostsMoreThanItBrings() throws Exception {
		add("with-lib.jar", mod("app", "1", "").bytes("new.jar", mod("lib", "3", "").toBytes())
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("lib", "3", "new.jar")));
		add("lib.jar", mod("lib", "1", needs("lib", "tools", "")));
		add("tools.jar", mod("bit", "1", "[[mods]]\nmodId = \"tools\"\nversion = \"1\"\n")
				.bytes("bit.jar", mod("bit", "1", needs("bit", "lib", "type = \"optional\"\nversionRange = \"[1]\"")).toBytes())
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("bit", "1", "bit.jar")));
		assertEquals(List.of("tools.jar", "with-lib.jar", "with-lib.jar > new.jar"), settle());
	}

	/** The newer copy would be used instead of the second mod of a jar that is there, which then would lose the first one too. */
	@Test
	void whatABrokenModBundlesIsTriedWithoutTheCopyThatCostsMoreThanItBrings() throws Exception {
		add("dead.jar", holding(broken(mod("lib", "3", ""), "lib"), mod("part", "3", "")));
		add("pair.jar", holding(mod("app", "2", "[[mods]]\nmodId = \"lib\"\nversion = \"2\"\n"), mod("lib", "3", "")));
		assertEquals(List.of("dead.jar > mod0.jar", "pair.jar"), settle());
	}

	@Test
	void copiesOfABrokenModCostFewLooks() throws Exception {
		TestJars evil = mod("evil", "1", "");
		List<String> entries = new ArrayList<>();
		for (int i = 1; i <= 40; i++) {
			evil.bytes(i + ".jar", broken(mod("lib", String.valueOf(i), ""), "lib").toBytes());
			entries.add(TranslationFixture.bundle("a" + i, "1", i + ".jar").replaceFirst("^\\{\"jars\": \\[", "").replaceFirst("]}$", ""));
		}
		add("evil.jar", evil.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", entries) + "]}"));
		add("good.jar", mod("good", "1", ""));
		assertEquals(List.of("good.jar"), settle());
		assertTrue(looks <= 2 * (Settling.PATIENCE + 2), looks + " looks");
	}
}
