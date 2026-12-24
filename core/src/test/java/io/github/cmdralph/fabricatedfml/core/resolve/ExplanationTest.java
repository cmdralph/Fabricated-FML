package io.github.cmdralph.fabricatedfml.core.resolve;

import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.after;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.incompatible;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.jar;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.mod;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.optional;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.requires;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.server;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

/** Why each jar isn't there, told of what is. */
class ExplanationTest {
	private static Resolution explain(List<Candidate> loaded, Candidate... others) {
		Releases releases = Releases.of(Stream.concat(loaded.stream(), Stream.of(others)).toList());
		return Resolver.explained(loaded, List.of(others), Map.of(), Map.of(), Map.of(), server(), releases);
	}

	private static String reason(Resolution resolution, Candidate candidate) {
		return resolution.disabled().stream().filter(one -> one.candidate() == candidate).findFirst().orElseThrow().reason();
	}

	/** That a newer one is there doesn't help who wants this one. */
	@Test
	void anOlderCopyThatCantBeLoadedIsNotJustIgnored() {
		Candidate old = new Candidate(new ModFile("other", "[1,)", "MIT", List.of(mod("lib", "1.0")), List.of(), List.of()), "old.jar", false, "old.jar");
		Resolution result = explain(List.of(jar(mod("lib", "2.0"))), old);
		assertEquals("LIB (lib) needs the language loader other, which is not available", reason(result, old));
		assertEquals(List.of(), result.warnings());
	}

	@Test
	void whatIsNotUsedIsWarnedOf() {
		assertEquals(List.of("LIB (lib) is there more than once: lib-2.0.jar (2.0) is used and lib-1.0.jar (1.0) is ignored"),
				explain(List.of(jar(mod("lib", "2.0"))), jar(mod("lib", "1.0"))).warnings());
	}

	@Test
	void whatAModNeedsMattersMoreThanItsPlace() {
		Candidate broken = Mods.withLoader("broken", "other", "[1,)");
		Candidate user = jar("user", requires("broken"), after("there"));
		assertEquals("USER (user) needs BROKEN (broken), which is disabled: BROKEN (broken) needs the language loader other, which is not available",
				reason(explain(List.of(jar("there", after("user"))), broken, user), user));
	}

	/** Beside each other only one of the two copies would be looked at. */
	@Test
	void eachCopyIsToldWhatIsWrongWithIt() {
		List<Candidate> there = List.of(jar("there", after("first")));
		Candidate old = jar(mod("first", "1.0", after("there")));
		Candidate newer = jar(mod("first", "2.0", after("there")));
		Candidate oldUser = jar(mod("user", "1.0", requires("first")));
		Candidate user = jar(mod("user", "2.0", requires("first")));
		Resolution result = explain(there, old, newer, oldUser, user);
		String circle = "these mods ask to load before one another in a circle: FIRST (first), THERE (there)";
		assertEquals(circle, reason(result, old));
		assertEquals(circle, reason(result, newer));
		assertEquals("USER (user) needs FIRST (first), which is disabled: " + circle, reason(result, oldUser));
		assertEquals("USER (user) needs FIRST (first), which is disabled: " + circle, reason(result, user));
	}

	/** By the rules for a whole folder it would be the one that is there that goes. */
	@Test
	void theOneThatIsThereIsNamed() {
		Candidate there = jar("both.jar", false, mod("both", "1.0"), mod("shared", "1.0"));
		Candidate other = jar("shared");
		assertEquals("SHARED (shared) is also in both.jar, and only one jar can provide it", reason(explain(List.of(there), other), other));
	}

	@Test
	void eachIsToldWhoCantBeUsedWithIt() {
		Candidate x = jar("x");
		Candidate y = jar("y");
		Resolution result = explain(List.of(jar("a", incompatible("x", "")), jar("b", incompatible("y", ""))), x, y);
		assertEquals("A (a) can't be used with X (x) 1.0", reason(result, x));
		assertEquals("B (b) can't be used with Y (y) 1.0", reason(result, y));
	}

	/** It would take the place of the older copy, whose wishes are gone then. */
	@Test
	void theCopyItWouldReplaceHasNoSay() {
		Candidate old = jar(mod("lib", "1.0", optional("part", "[2,)")));
		Candidate newer = jar("newer.jar", false, mod("lib", "2.0", incompatible("there", "")), mod("part", "1.0"));
		assertEquals("LIB (lib) can't be used with THERE (there) 1.0", reason(explain(List.of(old, jar("there")), newer), newer));
	}

	@Test
	void aModThatGoesWithAnotherOfItsJarSaysSo() {
		Candidate broken = new Candidate(new ModFile("other", "[1,)", "MIT", List.of(mod("part", "1.0")), List.of(), List.of()), "all.jar > part.jar", true, "all.jar");
		Candidate whole = jar("all.jar", false, mod("whole", "1.0"));
		assertEquals("its jar also holds part, which can't be loaded: PART (part) needs the language loader other, which is not available",
				reason(explain(List.of(jar("there")), broken, whole), whole));
	}

	@Test
	void whoNeedsSuchAModIsToldToo() {
		Candidate broken = new Candidate(new ModFile("other", "[1,)", "MIT", List.of(mod("part", "1.0")), List.of(), List.of()), "all.jar > part.jar", true, "all.jar");
		Candidate whole = jar("all.jar", false, mod("whole", "1.0"));
		Candidate user = jar("user", requires("whole"));
		assertEquals("USER (user) needs WHOLE (whole), which is disabled: its jar also holds part, which can't be loaded: "
				+ "PART (part) needs the language loader other, which is not available", reason(explain(List.of(jar("there")), broken, whole, user), user));
	}

	/** The old one is often left there when a mod is updated. */
	@Test
	void theCopyThatIsWantedIsTheOneToTellOf() {
		Candidate old = jar(mod("lib", "1.0", requires("minecraft", "[1]")));
		Candidate wanted = jar(mod("lib", "2.0", requires("absent")));
		Candidate user = jar("user", requires("lib", "[2,)"));
		assertEquals("USER (user) needs LIB (lib), which is disabled: LIB (lib) needs absent, which is not installed",
				reason(explain(List.of(jar("there")), old, wanted, user), user));
	}

	/** Such a mod is in every range. */
	@Test
	void aModWithoutAVersionIsNotCalledMissing() {
		Candidate lib = jar(mod("lib", Environment.NO_VERSION, requires("absent")));
		Candidate user = jar("user", requires("lib", "[2,)"));
		assertEquals("USER (user) needs LIB (lib), which is disabled: LIB (lib) needs absent, which is not installed",
				reason(explain(List.of(jar("there")), lib, user), user));
	}

	@Test
	void aModInAJarThatCantBeUsedIsNotCalledMissing() {
		Candidate user = jar("user", requires("lib"));
		Resolution result = Resolver.explained(List.of(jar("there")), List.of(user), Map.of(jar("lib"), "the jar can't be used"), Map.of(), Map.of(), server(),
				Releases.of(List.of(user)));
		assertEquals("USER (user) needs LIB (lib), which is disabled: the jar can't be used", reason(result, user));
		assertEquals(1, result.disabled().size());
	}

	/** With its copy of a library there, the language that one of the others needs isn't. */
	@Test
	void whatAModWouldDoToAnotherIsNotSaidAsIfItWereSo() {
		Candidate user = new Candidate(new ModFile("kotlin", "[1,)", "MIT", List.of(mod("user", "1.0")), List.of(), List.of()), "user.jar", false, "user.jar");
		Candidate other = jar("other");
		Resolution result = Resolver.explained(List.of(user), List.of(other), Map.of(), Map.of(), Map.of(), Map.of(),
				there -> there.contains(other) ? server() : server().withLoaders(Map.of("kotlin", "2"), Map.of()),
				Releases.of(List.of(user, other)));
		assertEquals("beside it user can't be loaded: USER (user) needs the language loader kotlin, which is not available", reason(result, other));
	}

	@Test
	void thereIsAlwaysAReason() {
		Candidate other = jar("other");
		assertEquals("it doesn't work together with those that are loaded", reason(explain(List.of(jar("there")), other), other));
	}

	/** A mod that is there does need it then, and has an older copy. */
	@Test
	void aNewerBundledCopyOfAModThatIsNeededIsNotCalledUnwanted() {
		Candidate lib = jar("other.jar > lib.jar", true, mod("lib", "2.0"));
		Candidate whole = jar("whole.jar", false, mod("whole", "1.0"));
		Candidate newer = new Candidate(new ModFile("javafml", "[1,)", "MIT", List.of(mod("lib", "3.0")), List.of(), List.of()), "whole.jar > lib.jar", true,
				"whole.jar", whole);
		assertEquals("the mod of whole.jar, which brings it, isn't loaded, and other.jar > lib.jar is used instead",
				reason(explain(List.of(jar("user", requires("lib")), lib), whole, newer), newer));
		// One that only gets along with it doesn't need it.
		assertEquals("the mod of whole.jar, which brings it, isn't loaded, and no mod that is loaded needs it",
				reason(explain(List.of(jar("friend", optional("lib", "")), lib), whole, newer), newer));
	}

	/** One small jar can bring all of these, and comparing each wish with each copy would take minutes. */
	@Test
	void manyWishesForManyCopiesEndSoon() {
		String lengthy = "1" + ".1".repeat(115) + ".";
		List<Candidate> others = new ArrayList<>();
		for (int i = 0; i < 400; i++) others.add(jar("zz-" + i + ".jar", false, mod("zz", lengthy + i, requires("nothing"))));
		for (int i = 0; i < 10; i++) others.add(jar("user" + i, wishes(2_000, Type.REQUIRED, "[" + lengthy + "399]")));
		Resolution result = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> explain(List.of(jar("there")), others.toArray(Candidate[]::new)));
		assertEquals(others.size(), result.disabled().size());
		String cause = "ZZ (zz) needs nothing, which is not installed";
		assertEquals(cause, reason(result, others.get(0)));
		assertEquals("USER9 (user9) needs ZZ (zz), which is disabled: " + cause, reason(result, others.get(409)));
	}

	@Test
	void manyWishesOfThoseThatAreThereEndSoon() {
		String lengthy = "1" + ".1".repeat(115) + ".";
		List<Candidate> loaded = new ArrayList<>();
		for (int i = 0; i < 10; i++) loaded.add(jar("user" + i, wishes(2_000, Type.OPTIONAL, "[" + lengthy + "0,)")));
		List<Candidate> others = new ArrayList<>();
		for (int i = 0; i < 400; i++) others.add(jar("zz-" + i + ".jar", false, mod("zz", lengthy + i)));
		Resolution result = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> explain(loaded, others.toArray(Candidate[]::new)));
		assertEquals(others.size(), result.disabled().size() + result.replaced().size());
	}

	private static Dependency[] wishes(int count, Type type, String range) {
		Dependency[] wishes = new Dependency[count];
		Arrays.fill(wishes, type == Type.REQUIRED ? requires("zz", range) : optional("zz", range));
		return wishes;
	}
}
