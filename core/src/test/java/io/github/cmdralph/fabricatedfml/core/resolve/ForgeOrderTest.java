package io.github.cmdralph.fabricatedfml.core.resolve;

import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.after;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.disabled;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.jar;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.loaded;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.mod;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.order;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.reason;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.requires;
import static io.github.cmdralph.fabricatedfml.core.resolve.Mods.withLoader;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.metadata.Dialect;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;

/** Where Forge checks and orders mods otherwise than NeoForge does. */
class ForgeOrderTest {
	private static final PlatformRules FORGE = new PlatformRules(Dialect.FORGE,
			Map.of("mod.forge", List.of("47.1.79"), "languageloader.javafml", List.of("46")));

	private static Environment forge(Map<String, String> fabric) {
		return new Environment(true, Map.of("minecraft", "1.20.1", "forge", "47.4.32"), fabric, Map.of("javafml", "47")).under(FORGE);
	}

	private static Environment plain() {
		return new Environment(true, Map.of("minecraft", "1.20.1", "forge", "47.4.32"), Map.of(), Map.of("javafml", "47"));
	}

	private static Resolution resolve(Environment environment, Candidate... candidates) {
		return Mods.resolve(List.of(candidates), Map.of(), environment);
	}

	private static List<String> ids(Resolution resolution) {
		return resolution.loaded().stream().flatMap(jar -> jar.file().mods().stream()).map(one -> one.id()).toList();
	}

	@Test
	void theModsOfOneJarStayTogether() {
		Candidate two = jar(mod("aa", "1"), mod("bb", "1", after("zz")));
		Candidate other = jar(mod("zz", "1"));
		// NeoForge moves the one mod, and Forge the jar.
		assertEquals(List.of("zz", "aa", "bb"), ids(resolve(forge(Map.of()), two, other)));
		assertEquals(List.of("aa", "bb", "zz"), sorted(ids(resolve(plain(), two, other))));
		assertEquals("aa", order(resolve(forge(Map.of()), two, other)).get(1));
	}

	private static List<String> sorted(List<String> ids) {
		return ids.stream().sorted().toList();
	}

	@Test
	void onlyAJarsFirstModStandsForItInAnotherModsOrder() {
		Candidate two = jar(mod("zz", "1"), mod("yy", "1"));
		assertEquals(List.of("zz", "aa"), order(resolve(forge(Map.of()), jar(mod("aa", "1", after("zz"))), two)));
		// Nothing is ordered by a second mod's name, so the hash map's order stays.
		assertEquals(order(resolve(forge(Map.of()), jar("aa"), two)), order(resolve(forge(Map.of()), jar(mod("aa", "1", after("yy"))), two)));
		assertEquals(List.of("zz", "aa"), order(resolve(plain(), jar(mod("aa", "1", after("yy"))), two)));
	}

	@Test
	void aCircleBetweenJarsIsRefusedThoughNoModIsInOne() {
		Candidate two = jar(mod("aa", "1"), mod("bb", "1", after("cc")));
		Candidate one = jar(mod("cc", "1", after("aa")));
		assertEquals(List.of("aa", "cc"), disabled(resolve(forge(Map.of()), two, one)).stream().sorted().toList());
		assertEquals(List.of(), disabled(resolve(plain(), two, one)));
	}

	@Test
	void theRangeOfForgeIsTriedAgainstWhatItAlsoCountsAs() {
		Candidate old = jar("old", requires("forge", "[47.1,47.2)"));
		assertEquals(List.of("old"), loaded(resolve(forge(Map.of()), old)));
		assertEquals(List.of("old"), disabled(resolve(plain(), old)));
		assertEquals(List.of("newer"), disabled(resolve(forge(Map.of()), jar("newer", requires("forge", "[48,)")))));
	}

	@Test
	void aLanguageLoadersRangeIsTriedAgainstWhatItAlsoCountsAs() {
		Candidate old = withLoader("old", "javafml", "[46,47)");
		assertEquals(List.of("old"), loaded(resolve(forge(Map.of()), old)));
		assertEquals(List.of("old"), disabled(resolve(plain(), old)));
	}

	@Test
	void aLibraryThatForgeTellsApartByItsFileIsKnownByThatName() {
		assertEquals("library:some.lib", JarTree.library("lib-1.0.jar", "some.lib", "1.0", false).identification());
		assertEquals("lib-1.0.jar", JarTree.library("lib-1.0.jar", "some.lib", "1.0", false).toldApartByFileName().identification());
	}

	@Test
	void noJarTakesThePlatformsName() {
		Candidate first = jar("forge");
		Candidate second = jar(mod("aa", "1"), mod("forge", "1"));
		Resolution result = resolve(forge(Map.of()), first, second);
		assertEquals(List.of(), result.loaded());
	}

	@Test
	void aForgeModsDependencyOnForgifiedFabricApiIsMetByFabricApi() {
		Environment environment = forge(Map.of("fabric-api-base", "0.4.0"));
		assertEquals(List.of("needs"), loaded(resolve(environment, jar("needs", requires("fabric_api_base")))));
		// The Fabric version is the one used.
		Resolution both = resolve(environment, jar("fabric_api_base"));
		assertEquals(List.of(), both.loaded());
		assertTrue(reason(both, "fabric_api_base").contains("Fabric"), both::toString);
	}

	/**
	 * A hash map of 64 buckets holds 49 ids until the next thing is put into it. That Forge lists the game's libraries twice
	 * is what makes it grow then, and every mod's place in it changes.
	 */
	@Test
	void theLibrariesOfTheGameThatForgeListsTwiceCountForTheSizeOfItsMap() {
		List<Candidate> jars = new ArrayList<>();
		for (int i = 0; i < 46; i++) jars.add(jar("mod" + i));
		Environment environment = forge(Map.of()).withFiles(List.of(JarTree.library("lib.jar", "lib", null, true).listedLast()), null);
		List<Integer> buckets = Resolver.found(jars, environment, List.of()).stream()
				.map(place -> (place.id().hashCode() ^ place.id().hashCode() >>> 16) & 127).toList();
		assertEquals(48, buckets.size());
		assertEquals(buckets.stream().sorted().toList(), buckets);
	}

	/**
	 * Forge's guava gives the maps of JarJar's selector 32 places where NeoForge's gives them 16, and of two copies of a
	 * library the selector takes the one it meets first.
	 */
	@Test
	void ofTwoCopiesTheOneIsTakenThatTheSelectorOfForgeMeetsFirst() {
		JarTree first = JarTree.of("first.jar", List.of(mod("first", "1")), true);
		JarTree second = JarTree.of("second.jar", List.of(mod("second", "1")), true);
		JarTree parent = JarTree.of("parent.jar", List.of(mod("parent", "1")), true);
		parent.bundle(new NestedJar("g", "lib", "[1.0,)", "1.0", "META-INF/jarjar/lib-1.0.jar", false), first);
		parent.bundle(new NestedJar("g", "lib", "[1.0,)", "2.0", "META-INF/jarjar/lib-2.0-5.jar", false), second);
		assertEquals(List.of(first), JarSelection.select(List.of(parent), Dialect.FORGE));
		assertEquals(List.of(second), JarSelection.select(List.of(parent), Dialect.NEOFORGE));
	}
}
