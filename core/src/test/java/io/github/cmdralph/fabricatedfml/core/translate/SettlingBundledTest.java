package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** A bundled mod is there for the one that brings it, or for others that need it. */
class SettlingBundledTest extends SettlingFolders {
	private static final String GONE = "whole, which brings it, isn't loaded, and no other mod needs it";

	private static TestJars part(String id, String toml) {
		return mod(id, "1", toml);
	}

	@Test
	void whatAModBundlesIsThereWithIt() throws Exception {
		add("whole.jar", holding(mod("whole", "1", ""), part("part", "")));
		assertEquals(List.of("whole.jar", "whole.jar > mod0.jar"), settle());
	}

	@Test
	void whatABrokenModBundlesGoesWithIt() throws Exception {
		add("whole.jar", holding(broken(mod("whole", "1", ""), "whole"), part("part", ""), part("second", needs("second", "part", ""))));
		add("fine.jar", mod("fine", "1", ""));
		assertEquals(List.of("fine.jar"), settle());
		assertEquals(GONE, reason("whole.jar > mod0.jar"));
		assertEquals(GONE, reason("whole.jar > mod1.jar"));
		assertEquals(List.of("fine.jar"), nextLaunch());
	}

	@Test
	void whatAModThatIsNotSupportedBundlesGoesWithIt() throws Exception {
		TestJars processor = TestJars.create().text("META-INF/services/api.Processor", "x");
		add("whole.jar", holding(mod("whole", "1", ""), processor, part("part", "")));
		assertEquals(List.of(), settle());
		assertEquals("its bundled jar mod0.jar can't be used: it changes classes itself", reason("whole.jar"));
		assertEquals(GONE, reason("whole.jar > mod1.jar"));
	}

	@Test
	void whatAModThatIsOffBundlesGoesWithIt() throws Exception {
		add("whole.jar", holding(mod("whole", "1", ""), part("part", "")));
		off = List.of("whole");
		assertEquals(List.of(), settle());
		assertEquals(GONE, reason("whole.jar > mod0.jar"));
	}

	/** The Fabric version brings what it needs itself. */
	@Test
	void whatAModWithAFabricVersionBundlesGoesWithIt() throws Exception {
		add("whole.jar", holding(mod("whole", "1", ""), part("part", "")));
		fabric = Map.of("whole", "1");
		assertEquals(List.of(), settle());
		assertEquals(GONE, reason("whole.jar > mod0.jar"));
	}

	@Test
	void whatAnotherModNeedsStaysWithAllThatNeeds() throws Exception {
		add("whole.jar", holding(broken(mod("whole", "1", ""), "whole"), part("base", ""), part("part", needs("part", "base", "")), part("alone", "")));
		add("user.jar", mod("user", "1", needs("user", "part", "")));
		assertEquals(List.of("user.jar", "whole.jar > mod0.jar", "whole.jar > mod1.jar"), settle());
		assertEquals(GONE, reason("whole.jar > mod2.jar"));
	}

	@Test
	void whatAnotherModOnlyLikesGoes() throws Exception {
		add("whole.jar", holding(broken(mod("whole", "1", ""), "whole"), part("part", "")));
		add("user.jar", mod("user", "1", needs("user", "part", "type = \"optional\"")));
		assertEquals(List.of("user.jar"), settle());
	}

	/** The older copy is the one of a mod that is there. */
	@Test
	void aCopyOfAModThatIsThereTakesThePlaceOfSuchAMod() throws Exception {
		add("whole.jar", holding(broken(mod("whole", "1", ""), "whole"), mod("part", "2", "")));
		add("other.jar", holding(mod("other", "1", ""), mod("part", "1", "")));
		assertEquals(List.of("other.jar", "other.jar > mod0.jar"), settle());
	}

	/** The mod that brings it is there, if from another jar. */
	@Test
	void whatAnOlderCopyOfALoadedModBundlesIsThere() throws Exception {
		add("whole-1.jar", holding(mod("whole", "1", ""), part("part", "")));
		add("whole-2.jar", mod("whole", "2", ""));
		assertEquals(List.of("whole-1.jar > mod0.jar", "whole-2.jar"), settle());
	}

	/** As its second mod, too. */
	@Test
	void whatAModBundlesIsThereWithACopyInAnotherJar() throws Exception {
		add("whole.jar", holding(broken(mod("whole", "1", ""), "whole"), part("part", "")));
		add("all.jar", mod("all", "1", "[[mods]]\nmodId = \"whole\"\nversion = \"1\"\n"));
		assertEquals(List.of("all.jar", "whole.jar > mod0.jar"), settle());
	}

	@Test
	void whatABundledModThatStaysBundlesIsThereToo() throws Exception {
		TestJars middle = holding(part("middle", ""), part("inner", ""));
		add("whole.jar", holding(broken(mod("whole", "1", ""), "whole"), middle));
		assertEquals(List.of(), settle());
		assertEquals("middle, which brings it, isn't loaded, and no other mod needs it", reason("whole.jar > mod0.jar > mod0.jar"));
		add("user.jar", mod("user", "1", needs("user", "middle", "")));
		assertEquals(List.of("user.jar", "whole.jar > mod0.jar", "whole.jar > mod0.jar > mod0.jar"), settle());
	}

	/** As on the platform without that jar. */
	@Test
	void aModThatNeedsOneWithoutSayingSoIsToldWhatIsMissing() throws Exception {
		add("whole.jar", holding(broken(mod("whole", "1", ""), "whole"), TranslationFixture.mod("part", "",
				TranslationFixture.type("part/Api", null, writer -> SettlingCase.constructor(writer, "java/lang/Object")))));
		add("user.jar", TranslationFixture.mod("user", "", TranslationFixture.type("user/Main", "part/Api", "Lapi/Mod;",
				writer -> SettlingCase.constructor(writer, "part/Api"))));
		assertEquals(List.of(), settle());
		assertTrue(reason("user.jar").contains("part/Api"), reason("user.jar"));
	}

	@Test
	void whatIsNeededFromOneJarKeepsNothingOfAnother() throws Exception {
		add("dead.jar", holding(broken(mod("dead", "1", ""), "dead"), part("part", ""), part("rest", "")));
		add("whole.jar", holding(mod("whole", "1", ""), part("alone", "")));
		add("user.jar", mod("user", "1", needs("user", "part", "")));
		fabric = Map.of("whole", "1");
		assertEquals(List.of("dead.jar > mod0.jar", "user.jar"), settle());
	}

	/** The reason is what is wrong with it, not that nobody needs it. */
	@Test
	void whoNeedsABrokenOneIsToldWhatIsWrongWithIt() throws Exception {
		add("whole.jar", holding(mod("whole", "1", needs("whole", "gone", "")), broken(part("part", ""), "part")));
		add("user.jar", mod("user", "1", needs("user", "part", "")));
		assertEquals(List.of(), settle());
		assertTrue(reason("whole.jar > mod0.jar").contains("gone/Type"), reason("whole.jar > mod0.jar"));
		assertTrue(reason("user.jar").startsWith("user needs part, which is disabled: ") && reason("user.jar").contains("gone/Type"), reason("user.jar"));
	}

	/** While it was there, the other and what that brings were not. */
	@ParameterizedTest
	@ValueSource(strings = { "broken", "lacking" })
	void aModThatOnlyWhatIsLeftOfAnotherRulesOutIsThere(String how) throws Exception {
		TestJars dead = how.equals("broken") ? broken(mod("dead", "1", ""), "dead") : mod("dead", "1", needs("dead", "gone", ""));
		add("dead.jar", holding(dead, part("qqq", "")));
		add("whole.jar", holding(mod("whole", "1", needs("whole", "part", "") + cantBeUsedWith("whole", "qqq")), part("part", "")));
		assertEquals(List.of("whole.jar", "whole.jar > mod0.jar"), settle());
		assertEquals(List.of("whole.jar", "whole.jar > mod0.jar"), nextLaunch());
	}

	@ParameterizedTest
	@ValueSource(strings = { "broken", "lacking" })
	void aModMayNeedOneOfAJarAndRuleOutAnother(String how) throws Exception {
		TestJars dead = how.equals("broken") ? broken(mod("dead", "1", ""), "dead") : mod("dead", "1", needs("dead", "gone", ""));
		add("dead.jar", holding(dead, part("part", ""), part("second", "")));
		add("xxx.jar", mod("xxx", "1", needs("xxx", "part", "") + cantBeUsedWith("xxx", "second")));
		assertEquals(List.of("dead.jar > mod0.jar", "xxx.jar"), settle());
	}

	/** Each version in turn would take all the others' place. */
	@ParameterizedTest
	@ValueSource(strings = { "broken", "lacking" })
	void aThousandCopiesLeftOfAModAreGoneAtOnce(String how) throws Exception {
		TestJars[] copies = IntStream.rangeClosed(1, 1000).mapToObj(i -> mod("part", String.valueOf(i), "")).toArray(TestJars[]::new);
		TestJars dead = how.equals("broken") ? broken(mod("dead", "1", ""), "dead") : mod("dead", "1", needs("dead", "gone", ""));
		add("dead.jar", holding(dead, copies));
		add("fine.jar", mod("fine", "1", ""));
		assertEquals(List.of("fine.jar"), assertTimeoutPreemptively(Duration.ofSeconds(60), () -> settle()));
		assertTrue(looks < 8, looks + " looks");
	}

	/** Beside it the other didn't fit. */
	@Test
	void whatDidNotFitBesideSuchAModIsTriedAgain() throws Exception {
		add("whole.jar", holding(broken(mod("whole", "1", ""), "whole"), part("part", "")));
		add("rival.jar", mod("rival", "1", cantBeUsedWith("rival", "part")));
		assertEquals(List.of("rival.jar"), settle());
	}
}
