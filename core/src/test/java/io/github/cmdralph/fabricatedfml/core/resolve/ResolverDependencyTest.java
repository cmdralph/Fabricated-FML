package io.github.cmdralph.fabricatedfml.core.resolve;

import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.dependency;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.disabled;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.discouraged;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.environment;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.incompatible;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.jar;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.loaded;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.mod;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.optional;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.reason;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.requires;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.resolve;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.withLoader;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Ordering;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Side;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

class ResolverDependencyTest {
	@Test
	void requiredDependencyPresentInRangeLoads() {
		Resolution result = resolve(jar("app", requires("lib", "[1.0,)"), requires("minecraft", "[26.3]")), jar("lib"));
		assertEquals(List.of("lib", "app"), loaded(result));
		assertEquals(List.of(), result.disabled());
		assertEquals(List.of(), result.warnings());
	}

	@Test
	void missingDependencyDisablesTheModAndEverythingThatNeedsIt() {
		Resolution result = resolve(jar("app", requires("lib", "[2.0,)")), jar("addon", requires("app")), jar("top", requires("addon")),
				jar("other"));
		assertEquals(List.of("other"), loaded(result));
		assertEquals("APP (app) needs lib 2.0 or later, which is not installed", reason(result, "app"));
		assertEquals("ADDON (addon) needs APP (app), which is disabled: APP (app) needs lib 2.0 or later, which is not installed",
				reason(result, "addon"));
		assertEquals("TOP (top) needs ADDON (addon), which is disabled: APP (app) needs lib 2.0 or later, which is not installed",
				reason(result, "top"));
	}

	@Test
	void wrongVersionNamesWhatIsThere() {
		Resolution result = resolve(jar("app", requires("lib", "[2.0,)")), jar("lib"), jar("old", requires("minecraft", "[1.20.1]")));
		assertEquals(List.of("lib"), loaded(result));
		assertEquals("APP (app) needs LIB (lib) 2.0 or later, but 1.0 is installed", reason(result, "app"));
		assertEquals("OLD (old) needs minecraft 1.20.1, but 26.3 is installed", reason(result, "old"));
	}

	@Test
	void jarWithoutAVersionFitsEveryRange() {
		assertEquals(List.of("lib", "app"), loaded(resolve(jar("app", requires("lib", "[2.0,)")), jar(mod("lib", "0.0NONE")))));
	}

	@Test
	void brokenRangeDisablesTheModNamingIt() {
		Resolution result = resolve(jar("app", requires("lib", "[[")), jar("lib"));
		assertEquals("APP (app) has a broken version range for LIB (lib)", reason(result, "app"));
	}

	@Test
	void overlongVersionsAndRangesAreRefused() {
		Resolution result = resolve(jar("app", requires("lib", "[" + " ".repeat(1000))), jar(mod("big", "1" + "-1".repeat(500))),
				jar("lib"));
		assertEquals(List.of("lib"), loaded(result));
		assertEquals("its mods.toml has a version or version range that is too long", reason(result, "app"));
		assertEquals(List.of("app", "big"), disabled(result));
	}

	@Test
	void dependencyOfTheOtherSideDoesNotCount() {
		var clientOnly = dependency("screens", Type.REQUIRED, "", Ordering.NONE, Side.CLIENT);
		assertEquals(List.of("app"), loaded(Resolver.resolve(List.of(jar("app", clientOnly)), Map.of(), environment(false, Map.of()))));
		Resolution client = Resolver.resolve(List.of(jar("app", clientOnly)), Map.of(), environment(true, Map.of()));
		assertEquals(List.of("app"), disabled(client));
	}

	@Test
	void optionalDependencyOnlyCountsWhenPresent() {
		assertEquals(List.of("app"), loaded(resolve(jar("app", optional("lib", "[2.0,)")))));
		assertEquals(List.of("lib", "app"), loaded(resolve(jar("app", optional("lib", "[1.0,)")), jar("lib"))));
		Resolution result = resolve(jar("app", optional("lib", "[2.0,)")), jar("lib"));
		assertEquals("APP (app) only works with LIB (lib) 2.0 or later, but 1.0 is installed", reason(result, "app"));
	}

	@Test
	void optionalDependencyOnADisabledModIsNoProblem() {
		Resolution result = resolve(jar("app", optional("lib", "[2.0,)")), jar("lib", requires("gone")));
		assertEquals(List.of("app"), loaded(result));
		assertEquals(List.of("lib"), disabled(result));
	}

	@Test
	void incompatibleModDisablesOnlyTheOneDeclaringIt() {
		Resolution result = resolve(jar("app", incompatible("rival", "[1.0,)")), jar("rival"));
		assertEquals(List.of("rival"), loaded(result));
		assertEquals("APP (app) can't be used with RIVAL (rival) 1.0", reason(result, "app"));
		assertEquals(List.of("app", "rival"), loaded(resolve(jar("app", incompatible("rival", "[2.0,)")), jar("rival"))));
		assertEquals(List.of("app"), loaded(resolve(jar("app", incompatible("rival", "")), jar("rival", requires("gone")))));
	}

	@Test
	void discouragedModsWarnAndLoadAll() {
		Resolution result = resolve(jar("app", discouraged("one"), discouraged("two"), discouraged("none")), jar("one"), jar("two"));
		assertEquals(3, result.loaded().size());
		assertEquals(List.of("APP (app) advises against using it with ONE (one) 1.0",
				"APP (app) advises against using it with TWO (two) 1.0"), result.warnings());
	}

	@Test
	void aJarsWarningsAreLimitedAndTheOthersStay() {
		Dependency[] many = new Dependency[50];
		Arrays.setAll(many, i -> new Dependency("one", Type.DISCOURAGED, "", "for reason " + i, Ordering.NONE, Side.BOTH));
		List<String> warnings = resolve(jar("app", many), jar("other", discouraged("one")), jar("one")).warnings();
		assertEquals(22, warnings.size(), warnings.toString());
		assertTrue(warnings.contains("app-1.0.jar has 30 more warnings of this kind"), warnings.toString());
		assertTrue(warnings.contains("OTHER (other) advises against using it with ONE (one) 1.0"), warnings.toString());
	}

	/** What a jar bundles is a mod of its own, but the player sees one file. */
	@Test
	void theModsOfOneJarShareItsWarnings() {
		Candidate[] all = new Candidate[41];
		Arrays.setAll(all, i -> i == 40 ? jar("one") : Mods.jar("pack.jar > in" + i + ".jar", true, Mods.mod("in" + i, "1.0", discouraged("one"))));
		List<String> warnings = resolve(all).warnings();
		assertEquals(21, warnings.size(), warnings.toString());
		assertTrue(warnings.contains("pack.jar has 20 more warnings of this kind"), warnings.toString());
	}

	@Test
	void oneFailingModDisablesTheWholeJar() {
		Resolution result = resolve(jar(mod("first", "1.0"), mod("second", "1.0", requires("gone"))), jar("app", requires("first")));
		assertEquals(List.of(), loaded(result));
		assertEquals("SECOND (second) needs gone, which is not installed", reason(result, "first"));
		assertTrue(reason(result, "app").endsWith("which is disabled: SECOND (second) needs gone, which is not installed"));
	}

	@Test
	void languageLoaderMustBeThereInAFittingVersion() {
		Resolution result = resolve(withLoader("fits", "javafml", "[12,)"), withLoader("any", "javafml", null),
				withLoader("newer", "javafml", "[13,)"), withLoader("scripted", "kotlin", "[1,)"), withLoader("bad", "javafml", "[["),
				jar("app", requires("newer")));
		assertEquals(List.of("any", "fits"), loaded(result));
		assertEquals("NEWER (newer) needs the language loader javafml 13 or later, but 12.0 is there", reason(result, "newer"));
		assertEquals("SCRIPTED (scripted) needs the language loader kotlin, which is not available", reason(result, "scripted"));
		assertEquals("BAD (bad) has a broken version range for its language loader javafml", reason(result, "bad"));
		assertTrue(reason(result, "app").contains("needs NEWER (newer), which is disabled: NEWER (newer) needs the language"));
	}

	@Test
	void fabricModReplacesTheCandidateAndAnswersForIt() {
		Environment fabric = environment(false, Map.of("lib", "2.1.0+26.3"));
		Resolution result = Resolver.resolve(List.of(jar("lib"), jar("app", requires("lib", "(,2.1.0]")),
				jar("picky", requires("lib", "[3.0,)"))), Map.of(), fabric);
		assertEquals(List.of("app"), loaded(result));
		assertEquals("the Fabric version is used: LIB (lib) is also installed as a Fabric mod", reason(result, "lib"));
		assertEquals("PICKY (picky) needs LIB (lib) 3.0 or later, but 2.1.0+26.3 is installed", reason(result, "picky"));
	}

	@Test
	void aFabricIdWithADashIsThePlatformsWithAnUnderscore() {
		Environment fabric = environment(false, Map.of("my-lib", "2.0", "a-b", "1.0"));
		Resolution result = Resolver.resolve(List.of(jar("my_lib"), jar("a.b"), jar("app", requires("my_lib", "[2.0,)"))), Map.of(), fabric);
		assertEquals(List.of("app"), loaded(result));
		assertEquals("the Fabric version is used: MY_LIB (my_lib) is also installed as a Fabric mod", reason(result, "my_lib"));
		assertEquals("the Fabric version is used: A.B (a.b) is also installed as a Fabric mod", reason(result, "a.b"));
	}

	@Test
	void aFabricVersionThatCantBeComparedFitsEveryRange() {
		Environment fabric = environment(false, Map.of("lib", "mc26.3-beta", "odd", "+7"));
		assertEquals(List.of("app"), loaded(Resolver.resolve(List.of(jar("app", requires("lib", "[2.0,)"), requires("odd", "[1,)"))), Map.of(), fabric)));
	}

	@Test
	void fabricModsAreListedAsThePlatformWritesThem() {
		assertEquals(Map.of("my_lib", "2.0", "odd", "0.0NONE"),
				environment(false, Map.of("my-lib", "2.0+26.3", "odd", "beta", "9lives", "1.0")).fabricMods());
	}

	@Test
	void aRangeThatNamesABuildIsComparedWithTheWholeVersion() {
		Candidate exact = jar("exact", requires("my_lib", "[1.2.3+mc26.3,)"));
		Candidate other = jar("other", requires("lib", "[1.0,1.2.3]"));
		Environment fabric = environment(false, Map.of("my-lib", "1.2.3+mc26.3", "lib", "1.2.3+mc26.3"))
				.askedBy(List.of(exact.file(), other.file()));
		assertEquals(List.of("exact", "other"), loaded(Resolver.resolve(List.of(exact, other), Map.of(), fabric)));
		assertEquals(Map.of("my_lib", "1.2.3", "lib", "1.2.3"), fabric.fabricMods());
	}

	/** One mod's range would otherwise turn off another that asks for the same Fabric mod. */
	@Test
	void aRangeThatNamesABuildSaysNothingAboutTheOthers() {
		Candidate exact = jar("exact", requires("lib", "[1.2+mc26.3,)"));
		Candidate plain = jar("plain", requires("lib", "[1.0,1.2]"));
		Candidate later = jar("later", requires("lib", "[1.2+mc26.4,)"));
		Environment fabric = environment(false, Map.of("lib", "1.2+mc26.3")).askedBy(List.of(exact.file(), plain.file(), later.file()));
		Resolution result = Resolver.resolve(List.of(exact, plain, later), Map.of(), fabric);
		assertEquals(List.of("exact", "plain"), loaded(result));
		assertEquals(List.of("later"), disabled(result));
	}

	@Test
	void anIdWithADotIsFoundUnderFabricsDashAndListedToo() {
		Candidate app = jar("app", requires("my.lib"));
		Environment fabric = environment(false, Map.of("my-lib", "2.0")).askedBy(List.of(app.file()));
		assertEquals(List.of("app"), loaded(Resolver.resolve(List.of(app), Map.of(), fabric)));
		assertEquals(Map.of("my_lib", "2.0", "my.lib", "2.0"), fabric.fabricMods());
	}

	@Test
	void whatIsProvidedAnywayIsNotListedAsAFabricMod() {
		assertEquals(Map.of(), environment(false, Map.of("neoforge", "1.0")).fabricMods());
	}

	@Test
	void idsOfOurOwnPartsAreRefused() {
		Resolution result = resolve(jar("fabricated.fml"), jar("fabricated.fml.runtime"), jar("fabricated_fml"), jar("fabricated.fmlx"));
		assertEquals(List.of("fabricated.fmlx", "fabricated_fml"), loaded(result));
	}

	@Test
	void idsThatFabricLoaderUsesAreRefused() {
		assertEquals(List.of("fabricloader", "java"), disabled(resolve(jar("java"), jar("fabricloader"))));
	}

	@Test
	void whatNeedsAnUnusableModIsToldWhy() {
		Resolution result = Resolver.resolve(List.of(jar("app", requires("core"))), Map.of(jar("core"), "it changes classes itself"), Mods.server());
		assertEquals(List.of("app", "core"), disabled(result));
		assertEquals("it changes classes itself", reason(result, "core"));
		assertEquals("APP (app) needs CORE (core), which is disabled: it changes classes itself", reason(result, "app"));
	}

	@Test
	void jarSharingOneIdWithAFabricModIsLeftOutWhole() {
		Resolution result = Resolver.resolve(List.of(jar(mod("main", "1.0"), mod("extra", "1.0")), jar("app", requires("main"))), Map.of(),
				environment(false, Map.of("extra", "1.0")));
		assertEquals(List.of(), loaded(result));
		assertEquals("APP (app) needs MAIN (main), which is disabled: the Fabric version is used: EXTRA (extra) is also installed as "
				+ "a Fabric mod", reason(result, "app"));
	}

	@Test
	void idOfTheGameIsRefused() {
		Resolution result = resolve(jar("neoforge"), jar("app", requires("neoforge", "[26,)")));
		assertEquals(List.of("app"), loaded(result));
		assertEquals("NEOFORGE (neoforge) has the id of something the game already provides", reason(result, "neoforge"));
	}

	/** The reason a mod gives is shown in the log, where a line of its own could look like ours. */
	@Test
	void aReasonStaysOnOneLine() {
		String reason = reason(resolve(jar("app", new Dependency("rival", Type.INCOMPATIBLE, "[1.0,)", "x\n[LOADED] forged", Ordering.NONE, Side.BOTH)), jar("rival")), "app");
		assertTrue(reason.contains("forged"), reason);
		assertTrue(reason.chars().noneMatch(Character::isISOControl), reason);
	}
}
