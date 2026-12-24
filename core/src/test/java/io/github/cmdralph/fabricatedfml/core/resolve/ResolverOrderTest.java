package io.github.cmdralph.fabricatedfml.core.resolve;

import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.after;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.before;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.disabled;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.environment;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.jar;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.loaded;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.mod;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.order;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.reason;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.requires;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.resolve;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.server;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.shuffled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;

class ResolverOrderTest {
	@Test
	void orderingDecidesTheOrderAndRequirementsDont() {
		assertEquals(List.of("b", "a", "c"), order(resolve(jar("a", after("b")), jar("b", requires("c")), jar("c"))));
		assertEquals(List.of("z", "a"), order(resolve(jar("a"), jar("z", before("a")))));
		assertEquals(List.of("a", "b"), order(resolve(jar("b"), jar("a", after("absent")))));
		assertEquals(List.of("a", "b"), order(resolve(jar("b"), jar("a", before("b"), requires("b")))));
	}

	/** What NeoForge 26.4.1 made of eighty mods: its jars with what their mods want to load after, and then its order. */
	@Test
	void modsLoadInTheOrderNeoForgeLoadsThemIn() throws Exception {
		List<Candidate> jars = new ArrayList<>();
		Set<String> order = new LinkedHashSet<>();
		try (InputStream in = getClass().getResourceAsStream("neoforge-order.txt")) {
			for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
				String[] parts = line.split(": ");
				if (parts[0].equals("order")) {
					order.addAll(List.of(parts[1].split(" ")));
					continue;
				}
				ModFile.Mod[] mods = Arrays.stream(parts[1].split(", ")).map(one -> one.split(" >"))
						.map(one -> mod(one[0], "1.0", Arrays.stream(one).skip(1).map(Mods::after).toArray(Dependency[]::new))).toArray(ModFile.Mod[]::new);
				jars.add(jar(parts[0], parts[0].contains(" > "), mods));
			}
		}
		jars = bundledByTheirJars(jars);
		assertEquals(80, order.size());
		Set<String> firsts = jars.stream().map(jar -> jar.file().first().id()).collect(Collectors.toSet());
		assertEquals(order.stream().filter(firsts::contains).toList(), order(resolve(shuffled(jars, 1).toArray(Candidate[]::new))));

		// The runtime's sorter starts from this order. It moves none that asks for no other, the game and NeoForge among them.
		Set<String> platform = Set.of("minecraft", "neoforge");
		Set<String> unmoved = new HashSet<>(platform);
		jars.stream().filter(jar -> jar.file().mods().stream().allMatch(mod -> mod.dependencies().isEmpty())).forEach(jar -> unmoved.add(jar.file().first().id()));
		List<Resolver.Place> found = Resolver.found(shuffled(jars, 2), server(), List.of());
		assertEquals(order.stream().filter(unmoved::contains).toList(), found.stream().map(Resolver.Place::id).filter(unmoved::contains).toList());
		assertEquals(jars.size() + platform.size(), found.size());
		assertEquals(platform, found.stream().filter(place -> place.jar() == null).map(Resolver.Place::id).collect(Collectors.toSet()));
	}

	/** The record names no artifacts, so each bundled jar stands for one of its own name. */
	private static List<Candidate> bundledByTheirJars(List<Candidate> jars) {
		Map<String, JarTree> trees = new HashMap<>();
		List<Candidate> with = new ArrayList<>();
		for (Candidate jar : jars) {
			JarTree tree = JarTree.of(jar.source(), jar.file().mods(), true);
			trees.put(jar.source(), tree);
			with.add(new Candidate(jar.file(), jar.source(), jar.nested(), jar.jar(), null, tree));
		}
		trees.forEach((source, tree) -> {
			if (!source.contains(" > ")) return;
			String file = source.substring(source.indexOf(" > ") + 3);
			trees.get(source.substring(0, source.indexOf(" > ")))
					.bundle(new NestedJar("g", file, "[1,)", "1", "META-INF/jarjar/" + file), tree);
		});
		return with;
	}

	/** What a jar that isn't loaded bundles, or a version that FML would not take, has no place in FML's lists. */
	@Test
	void aModThatFmlsListsDontHoldIsLast() {
		List<Candidate> jars = List.of(jar("a.jar", false, mod("a", "1.0")), jar("gone.jar > b.jar", true, mod("b", "1.0")),
				jar("c.jar", false, mod("c", "1.0")));
		List<String> found = found(jars);
		assertEquals(5, found.size());
		assertEquals("b", found.get(4));
		assertEquals(List.of("a", "c", "b"), order(Mods.resolve(jars, Map.of(), server())));
	}

	/** The ids that FML's sorter starts from beside these files. */
	private static List<String> found(List<Candidate> jars, JarTree... files) {
		return Resolver.found(jars, server().withFiles(List.of(files), null), List.of()).stream().map(Resolver.Place::id).toList();
	}

	private static List<Candidate> mods(int count) {
		return IntStream.range(0, count).map(i -> i * 7919 % 1000).mapToObj(i -> jar("mod" + i + ".jar", false, mod("mod" + i, "1.0"))).toList();
	}

	/** The game's and the platform's own files are there all the same, and every mod needs them. */
	@Test
	void aLibraryNamedLikeTheGameTakesNoPlaceOfIts() {
		for (int count = 0; count < 30; count++) {
			List<String> found = found(mods(count), JarTree.library("a.jar", "minecraft", "99", false), JarTree.library("b.jar", "neoforge", "99", false));
			assertEquals(found(mods(count)), found);
			assertEquals(count + 2, found.size());
		}
	}

	/** Which of them is found first says nothing: FML keeps the newest, and a jar without a version is older than any. */
	@Test
	void aLibraryNamedLikeAModTakesNoPlaceOfIts() {
		for (int count = 1; count < 30; count++) {
			assertEquals(found(mods(count)), found(mods(count), JarTree.library("a.jar", "mod0", null, false)));
			JarTree suite = JarTree.library("suite.jar", "suite", null, false);
			suite.bundle(new NestedJar("g", "a", "[1,)", "1", "a.jar"), JarTree.library("a.jar", "mod0", null, false));
			assertEquals(found(mods(count), JarTree.library("suite.jar", "suite", null, false)), found(mods(count), suite));
		}
	}

	@Test
	void ofTwoVersionsOfALibraryOnlyTheNewerCounts() {
		JarTree old = JarTree.library("lib-1.jar", "lib", "1.9", false);
		for (int i = 0; i < 40; i++) old.bundle(new NestedJar("g", "old" + i, "[1,)", "1", i + ".jar"), JarTree.library(i + ".jar", "old" + i, null, false));
		JarTree newer = JarTree.library("lib-2.jar", "lib", "1.10", false);
		for (int count = 0; count < 30; count++) assertEquals(found(mods(count), newer), found(mods(count), old, newer));
		// So many files more do change the order.
		assertTrue(IntStream.range(0, 30).anyMatch(count -> !found(mods(count), newer).equals(found(mods(count), old))));
	}

	/** A library that calls itself a mod is a file in FML's list, but has no mod that others could load after. */
	@Test
	void aFileWithoutModsHasNoPlaceAmongThem() {
		assertFalse(found(mods(3), JarTree.library("a.jar", "some.lib", null, true)).contains("some.lib"));
	}

	/** Both the platform and a Fabric mod are in the list that FML sorts. */
	@Test
	void whatIsNoCandidateStandsBetweenModsToo() {
		assertEquals(List.of("b", "a"), order(resolve(jar("a", after("neoforge")), jar("b", before("neoforge")))));
		assertEquals(List.of("b", "a"), order(Mods.resolve(List.of(jar("a", after("sodium")), jar("b", before("sodium"))), Map.of(),
				environment(false, Map.of("sodium", "1.0")))));
	}

	/** FML has mods in a list, and jars in the order their first mods come in there. */
	@Test
	void aJarGoesWhereTheFirstOfItsModsDoes() {
		assertEquals(List.of("b", "a"), order(resolve(jar(mod("a", "1.0", after("b")), mod("a_two", "1.0", after("b"))), jar("b"))));
		assertEquals(List.of("a", "b"), order(resolve(jar(mod("a", "1.0", after("b")), mod("a_two", "1.0", before("b"))), jar("b"))));
	}

	@Test
	void modsThatRequireEachOtherBothLoad() {
		Resolution result = resolve(jar("b", requires("a")), jar("a", requires("b")), jar("c", requires("a")));
		assertEquals(List.of("a", "b", "c"), loaded(result));
		assertEquals(List.of(), result.disabled());
	}

	@Test
	void orderingCircleDisablesItsModsAndTheirDependantsOnly() {
		Resolution result = resolve(jar("a", after("b")), jar("b", after("c")), jar("c", after("a")), jar("d", requires("a")),
				jar("e", after("a")));
		assertEquals(List.of("e"), loaded(result));
		assertEquals("these mods ask to load before one another in a circle: A (a), B (b), C (c)", reason(result, "a"));
		assertEquals(reason(result, "a"), reason(result, "c"));
		assertTrue(reason(result, "d").startsWith("D (d) needs A (a), which is disabled: these mods ask"));
	}

	@Test
	void jarsWhoseModsInterleaveStillLoad() {
		Resolution result = resolve(jar(mod("a1", "1.0", before("b")), mod("a2", "1.0", after("b"))), jar("b"));
		assertEquals(2, result.loaded().size());
		assertEquals(List.of(), result.disabled());
	}

	/** Maven's comparison of versions is no order for some, and sorting by it throws now and then. */
	@Test
	void versionsWithoutAnOrderAreNoTrouble() {
		List<String> odd = List.of("1", "1beta", "1.a.", "1.x-", "1alpha", "1-beta", "1.a", "1.x", "1-1", "1.0.x");
		for (int seed = 0; seed < 2000; seed++) {
			Random random = new Random(seed);
			List<Candidate> copies = new ArrayList<>(List.of(jar("good")));
			for (int i = 0; i < 40; i++) copies.add(jar("lib" + (10 + i) + ".jar", false, mod("lib", odd.get(random.nextInt(odd.size())))));
			Resolution result = resolve(copies.toArray(Candidate[]::new));
			assertEquals(List.of("good", "lib"), loaded(result));
			assertEquals(result.loaded(), Mods.resolve(shuffled(copies, seed), Map.of(), server()).loaded(), "seed " + seed);
		}
	}

	@Test
	void newestCopyWinsWithAWarning() {
		Resolution result = resolve(jar(mod("lib", "1.0")), jar(mod("lib", "1.10")), jar(mod("lib", "1.9")),
				jar("app", requires("lib", "[1.10,)")));
		assertEquals(List.of("app-1.0.jar", "lib-1.10.jar"), result.loaded().stream().map(Candidate::source).sorted().toList());
		assertEquals(List.of(), result.disabled());
		assertEquals(List.of("LIB (lib) is there more than once: lib-1.10.jar (1.10) is used and lib-1.0.jar (1.0) is ignored",
				"LIB (lib) is there more than once: lib-1.10.jar (1.10) is used and lib-1.9.jar (1.9) is ignored"), result.warnings());
	}

	@Test
	void installedJarBeatsABundledOneEvenIfItIsOlder() {
		Resolution result = resolve(jar("lib-1.0.jar", false, mod("lib", "1.0")), jar("app.jar > lib.jar", true, mod("lib", "2.0")));
		assertEquals(List.of("lib-1.0.jar"), result.loaded().stream().map(Candidate::source).toList());
		assertEquals(List.of("LIB (lib) is there more than once: lib-1.0.jar (1.0) is used and app.jar > lib.jar (2.0) is ignored"),
				result.warnings());
		Resolution quiet = resolve(jar("lib-2.0.jar", false, mod("lib", "2.0")), jar("app.jar > lib.jar", true, mod("lib", "1.0")));
		assertEquals(List.of(), quiet.warnings());
	}

	@Test
	void bundledJarWithOtherModsCompetesByVersion() {
		Resolution result = resolve(jar("lib-1.0.jar", false, mod("lib", "1.0")),
				jar("app.jar > lib.jar", true, mod("lib", "2.0"), mod("more", "2.0")));
		assertEquals(List.of("app.jar > lib.jar"), result.loaded().stream().map(Candidate::source).toList());
	}

	@Test
	void secondIdTwiceDisablesOneJar() {
		Resolution result = resolve(jar("bundle.jar", false, mod("bundle", "1.0"), mod("lib", "1.0")), jar(mod("lib", "1.0")));
		assertEquals(List.of("lib"), loaded(result));
		assertEquals("LIB (lib) is also in lib-1.0.jar, and only one jar can provide it", reason(result, "bundle"));
		Resolution two = resolve(jar("x.jar", false, mod("x", "1.0"), mod("shared", "1.0")),
				jar("y.jar", false, mod("y", "1.0"), mod("shared", "1.0")));
		assertEquals(List.of("x"), loaded(two));
		assertEquals(List.of("y"), disabled(two));
	}

	@Test
	void theResultDoesNotDependOnTheOrderOfTheInput() {
		List<Candidate> candidates = List.of(jar("a", requires("b"), after("c")), jar("b", requires("a")), jar("c"),
				jar(mod("c", "0.9")), jar("d", requires("missing")), jar("e", requires("d")), jar("f", after("g")),
				jar("g", after("f")), jar("bundle.jar", false, mod("h", "1.0"), mod("c", "1.0")),
				jar("dup.jar", false, mod("i", "1.0")), jar("dup2.jar", false, mod("i", "1.0")), jar("j", after("a")));
		Resolution expected = Mods.resolve(candidates, Map.of(), server());
		for (long seed = 0; seed < 50; seed++) assertEquals(expected, Mods.resolve(shuffled(candidates, seed), Map.of(), server()));
	}

	@Test
	void aBrokenJarTakesItsDependantsWithIt() {
		List<Candidate> mods = List.of(jar("app", requires("lib")), jar("top", requires("app")), jar("other"), jar("gone", requires("nothing")));
		Resolution result = Mods.resolve(mods, Map.of(jar("lib"), "it calls a method that does not exist"), server());
		assertEquals(List.of("other"), loaded(result));
		assertEquals(List.of("app", "gone", "lib", "top"), disabled(result));
		assertEquals("it calls a method that does not exist", reason(result, "lib"));
		assertEquals("TOP (top) needs APP (app), which is disabled: it calls a method that does not exist", reason(result, "top"));
		assertEquals("GONE (gone) needs nothing, which is not installed", reason(result, "gone"));
	}

	@Test
	void whatALeftOutCopyHadIsNamedWithTheOneThatIsUsed() {
		Resolution result = resolve(jar("app", requires("extra")), jar("old.jar", false, mod("lib", "1.0"), mod("extra", "1.0")), jar(mod("lib", "2.0")));
		assertEquals(List.of("lib"), loaded(result));
		assertEquals("APP (app) needs EXTRA (extra), which is disabled: lib-2.0.jar is used instead of old.jar", reason(result, "app"));
	}

	@Test
	void whatIsBetterLosesNothing() {
		Candidate one = jar("one");
		Candidate two = jar("two");
		Candidate newer = jar(mod("one", "1.1"));
		Releases releases = Releases.of(List.of(one, two, newer));
		assertTrue(releases.isBetter(List.of(one, two), List.of(one)));
		assertTrue(releases.isBetter(List.of(newer), List.of(one)));
		assertFalse(releases.isBetter(List.of(one), List.of(one)));
		assertFalse(releases.isBetter(List.of(one, two), List.of(newer)));
		assertFalse(releases.isBetter(List.of(two), List.of(one)));
	}

	@Test
	void aCircleThroughAFabricModOrTheGameIsCaught() {
		List<Candidate> mods = List.of(jar("one", before("jei")), jar("two", after("jei"), before("one")), jar("three", after("jei")),
				jar("four", before("minecraft"), after("minecraft")));
		Resolution result = Mods.resolve(mods, Map.of(), Mods.environment(false, Map.of("jei", "1.0")));
		assertEquals(Set.of("one", "three"), Set.copyOf(loaded(result)));
		assertEquals("these mods ask to load before one another in a circle: jei, ONE (one), TWO (two)", reason(result, "two"));
	}

	/** Or any mod could turn off two others by asking to load between them. */
	@Test
	void aModThatClosesACircleByItselfGoesAlone() {
		Resolution result = resolve(jar("app", after("lib")), jar("lib"), jar("evil", after("app"), before("lib")), jar("user", requires("app")));
		assertEquals(Set.of("app", "lib", "user"), Set.copyOf(loaded(result)));
		assertEquals("these mods ask to load before one another in a circle: APP (app), EVIL (evil), LIB (lib)", reason(result, "evil"));
		// Here c isn't the one: without it the other two still ask for a circle, and without a there is none.
		Resolution between = resolve(jar("a", after("b")), jar("b", after("a")), jar("c", after("a"), before("b")));
		assertEquals(List.of("c", "b"), order(between));
	}

	@Test
	void twoModsOfOneJarThatCloseACircleGoAlone() {
		Resolution result = resolve(jar("app", after("lib")), jar("lib"),
				jar("evil.jar", false, mod("evil", "1.0", after("app"), before("evil_two"))),
				jar("evil.jar > two.jar", true, mod("evil_two", "1.0", after("evil"), before("lib"))));
		assertEquals(List.of("lib", "app"), order(result));
	}

	/** Nobody names it, but the circle is there without it. */
	@Test
	void aModInTheMiddleOfAnothersCircleStays() {
		Resolution result = resolve(jar("app", after("lib")), jar("lib"), jar("between", after("lib"), before("app")),
				jar("evil", after("app"), before("lib")));
		assertEquals(List.of("lib", "between", "app"), order(result));
	}

	/** An id that others only mention, or ask for without an order, says nothing about who closes the circle. */
	@Test
	void aModThatOthersNameWithoutAnOrderStillGoesAlone() {
		Resolution result = resolve(jar("app", after("lib"), Mods.optional("evil", "")), jar("lib", requires("evil")), jar("other", Mods.optional("evil", "")),
				jar("evil", after("app"), before("lib")));
		assertEquals(List.of("evil", "lib"), disabled(result), "lib needs it");
		assertEquals(List.of("app", "other"), loaded(result));
	}

	/** Taking them out one by one would take as many looks at all of them. */
	@Test
	void manyCirclesInARowEndSoon() {
		int size = 5_000;
		List<Candidate> mods = new ArrayList<>();
		for (int i = 0; i < size; i++) {
			mods.add(i == 0 ? jar("m0") : jar("m" + i, new Dependency[] { after("m" + (i - 1)), before("m" + (i - 1)) }));
		}
		Resolution result = assertTimeoutPreemptively(Duration.ofSeconds(30), () -> Mods.resolve(mods, Map.of(), server()));
		assertEquals(size, result.loaded().size() + result.disabled().size());
		assertTrue(!result.disabled().isEmpty());
	}

	@Test
	void longChainsAndLargeCirclesResolveWithoutRecursion() {
		int size = 20_000;
		List<Candidate> chain = new ArrayList<>();
		List<Candidate> mutual = new ArrayList<>();
		List<Candidate> circle = new ArrayList<>();
		for (int i = 0; i < size; i++) {
			String next = "m" + (i + 1);
			chain.add(jar("m" + i, requires(next)));
			mutual.add(jar("m" + i, requires("m" + ((i + 1) % size))));
			circle.add(jar("m" + i, new Dependency[] { after("m" + ((i + 1) % size)) }));
		}
		assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
			Resolution broken = Mods.resolve(chain, Map.of(), server());
			assertEquals(size, broken.disabled().size());
			assertTrue(broken.disabled().stream().allMatch(r -> r.reason().length() < 300));
			assertEquals(size, Mods.resolve(mutual, Map.of(), server()).loaded().size());
			Resolution caught = Mods.resolve(circle, Map.of(), server());
			assertEquals(size, caught.disabled().size());
			assertTrue(caught.disabled().get(0).reason().endsWith(" and " + (size - 5) + " more"));
		});
	}
}
