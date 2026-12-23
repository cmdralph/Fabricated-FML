package io.github.cmdralph.fabricatedfml.core.nested;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.Random;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.VersionMemory;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars.Found;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJars.Selection;

class NestedJarsTest {
	private static String json(String range, String version, String path) {
		return "{\"jars\":[{\"identifier\":{\"group\":\"g\",\"artifact\":\"a\"},\"version\":{\"range\":\"" + range
				+ "\",\"artifactVersion\":\"" + version + "\"},\"path\":\"" + path + "\",\"isObfuscated\":false}]}";
	}

	private static Found<String> found(String artifact, String range, String version, String source) {
		return new Found<>(new NestedJar("g", artifact, range, version, "META-INF/jarjar/" + artifact + ".jar"), source, source, source);
	}

	private static List<String> chosen(Selection<String> selection) {
		return selection.chosen().stream().map(f -> f.jar().artifact() + " " + f.jar().version()).toList();
	}

	@Test
	void readsTheList() throws MetadataException {
		assertEquals(List.of(new NestedJar("g", "a", "[1,2)", "1.5", "META-INF/jarjar/a.jar")),
				NestedJars.parse(json("[1,2)", "1.5", "META-INF/jarjar/a.jar")));
		assertEquals(List.of(), NestedJars.parse("{}"));
		assertEquals(List.of(), NestedJars.parse("{\"jars\":[]}"));
	}

	/** As in Kotlin for Forge. */
	@Test
	void aGroupMayBeEmptyButNotMissing() throws MetadataException {
		String json = json("[1,)", "1", "a.jar");
		assertEquals("", NestedJars.parse(json.replace("\"g\"", "\"\"")).get(0).group());
		assertThrows(MetadataException.class, () -> NestedJars.parse(json.replace("\"group\":\"g\",", "")));
	}

	@Test
	void refusesPathsLeavingTheJar() {
		for (String path : List.of("../a.jar", "a/../../b.jar", "/etc/a.jar", "C:/a.jar", "a\\\\..\\\\b.jar", "a//b.jar", "./a.jar",
				"a/", "a\\u0000.jar")) {
			assertThrows(MetadataException.class, () -> NestedJars.parse(json("[1,)", "1", path)), path);
		}
	}

	@Test
	void refusesBrokenAndHostileLists() {
		String entry = "{\"identifier\":{\"group\":\"g\",\"artifact\":\"a\"},\"version\":{\"artifactVersion\":\"1\"},\"path\":\"a.jar\"}";
		for (String json : List.of("", "[]", "{\"jars\":1}", "{\"jars\":[1]}", "{\"jars\":[{}]}", json("[[", "1", "a.jar"),
				json("[1,)", "", "a.jar"), json("[1,)", "1".repeat(300), "a.jar"), json("[" + " ".repeat(300), "1", "a.jar"),
				json("[1,)", "1", ""), "[".repeat(100_000), "{\"jars\":[" + (entry + ",").repeat(1025) + "]}",
				json("[1,)", "1", "a.jar").replace("\"g\"", "7"))) {
			assertThrows(MetadataException.class, () -> NestedJars.parse(json), json.substring(0, Math.min(80, json.length())));
		}
	}

	/** Maven finds 1 newer than 1-1-beta, say, and that newer than something newer than 1; sorting by that throws now and then. */
	@Test
	void versionsWithoutAnOrderAreNoTrouble() {
		List<String> odd = List.of("1", "1beta", "1.a.", "1.x-", "1alpha", "1-beta", "1.a", "1.x", "1-1", "1.0.x");
		for (int seed = 0; seed < 2000; seed++) {
			Random random = new Random(seed);
			List<Found<String>> copies = new ArrayList<>();
			for (int i = 0; i < 40; i++) copies.add(found("a", "[0,)", odd.get(random.nextInt(odd.size())), "jar" + (10 + i)));
			List<String> chosen = chosen(NestedJars.select(copies, new VersionMemory()));
			Collections.shuffle(copies, random);
			assertEquals(chosen, chosen(NestedJars.select(copies, new VersionMemory())), "seed " + seed);
		}
	}

	@Test
	void picksTheHighestVersionInsideEveryRange() {
		Selection<String> selection = NestedJars.select(List.of(found("a", "[1.0,2.0)", "1.0", "x.jar"),
				found("a", "[1.0,1.9]", "1.9", "y.jar"), found("a", "[1.0,)", "1.10", "z.jar"), found("b", "[5,)", "1.0", "x.jar")), new VersionMemory());
		assertEquals(List.of("a 1.9", "b 1.0"), chosen(selection));
		assertEquals("y.jar", selection.chosen().get(0).handle());
		assertEquals(List.of(), selection.unmet());
	}

	@Test
	void rangesThatDoNotOverlapNameTheJarsLeftOut() {
		Selection<String> selection = NestedJars.select(List.of(found("a", "[1,2)", "1.5", "old.jar"),
				found("a", "[2,)", "2.0", "new.jar"), found("a", "[2,)", "2.1", "newer.jar")), new VersionMemory());
		assertEquals(List.of("a 2.1"), chosen(selection));
		assertEquals(1, selection.unmet().size());
		assertEquals("old.jar", selection.unmet().get(0).request().handle());
		assertEquals("old.jar asks for g:a 1 or later, before 2, but other mods need version 2.1", selection.unmet().get(0).reason());
	}

	@Test
	void noCopyFittingAnyRangeChoosesNone() {
		Selection<String> selection = NestedJars.select(List.of(found("a", "[3,)", "1.0", "x.jar"), found("a", "[[", "2.0", "y.jar")), new VersionMemory());
		assertEquals(List.of(), selection.chosen());
		assertEquals(2, selection.unmet().size());
		assertTrue(selection.unmet().stream().allMatch(u -> u.reason().endsWith("and no bundled copy fits")));
	}

	@Test
	void tooManyVersionsAreRefusedRatherThanCompared() {
		List<Found<String>> copies = new ArrayList<>();
		for (int i = 0; i < 2000; i++) copies.add(found("a", "[" + i + ",)", Integer.toString(i), i + ".jar"));
		Selection<String> selection = NestedJars.select(copies, new VersionMemory());
		assertEquals(List.of(), selection.chosen());
		assertEquals(2000, selection.unmet().size());
	}

	@Test
	void theSelectionDoesNotDependOnTheOrderOfTheCopies() {
		List<Found<String>> copies = new ArrayList<>(List.of(found("a", "[1,)", "2.0", "b.jar"), found("a", "[1,)", "2.0", "a.jar"),
				found("a", "[1,2)", "1.0", "c.jar"), found("c", "", "1", "a.jar")));
		Selection<String> expected = NestedJars.select(copies, new VersionMemory());
		for (long seed = 0; seed < 20; seed++) {
			Collections.shuffle(copies, new Random(seed));
			assertEquals(expected, NestedJars.select(copies, new VersionMemory()));
		}
	}

	private static Found<String> from(String owner, int entry, String range, String version) {
		return new Found<>(new NestedJar("g", "a", range, version, "META-INF/jarjar/a" + entry + ".jar"), owner + " > a" + entry + ".jar", owner, owner);
	}

	/** Its author could otherwise turn off every mod that bundles the library. */
	@Test
	void aJarCountsOnceForARangeHoweverOftenItListsIt() {
		List<Found<String>> copies = new ArrayList<>(List.of(from("good", 0, "[1.5,2)", "1.5")));
		for (int i = 0; i < 5; i++) copies.add(from("evil", i, "[0,1)", "0.4"));
		Selection<String> selection = NestedJars.select(copies, new VersionMemory());
		assertEquals(List.of("good"), selection.chosen().stream().map(Found::handle).toList());
		assertEquals(Set.of("evil"), selection.unmet().stream().map(unmet -> unmet.request().handle()).collect(Collectors.toSet()));
	}

	@Test
	void aJarHasOneVoteHoweverManyRangesItAsksFor() {
		List<Found<String>> copies = new ArrayList<>(List.of(from("good", 0, "[1.5,2)", "1.5"), from("other", 0, "[1.5,2)", "1.5")));
		for (int i = 0; i < 16; i++) copies.add(from("evil", i, "[0.4,0." + (50 + i) + ")", "0.4"));
		Selection<String> selection = NestedJars.select(copies, new VersionMemory());
		assertEquals("1.5", selection.chosen().get(0).jar().version());
		assertEquals(Set.of("evil"), selection.unmet().stream().map(unmet -> unmet.request().handle()).collect(Collectors.toSet()));
	}

	/** Two mods in one jar can want different versions, of which one can be had. */
	@Test
	void aJarOfTwoRangesThatDontOverlapGetsOneOfThem() {
		Selection<String> selection = NestedJars.select(List.of(from("bundle", 0, "[1,2)", "1.5"), from("bundle", 1, "[2,3)", "2.5")), new VersionMemory());
		assertEquals("2.5", selection.chosen().get(0).jar().version());
		assertEquals(List.of("[1,2)"), selection.unmet().stream().map(unmet -> unmet.request().jar().range()).toList());
	}

	@Test
	void onlyTheJarThatListsALibraryInTooManyVersionsIsRefused() {
		List<Found<String>> copies = new ArrayList<>(List.of(from("good", 0, "[1.5,2)", "1.5"), from("other", 0, "[1,2)", "1.6")));
		for (int i = 0; i < 400; i++) copies.add(from("evil", i, "[0," + (i + 1) + ")", "0." + i));
		Selection<String> selection = NestedJars.select(copies, new VersionMemory());
		assertEquals(List.of("other"), selection.chosen().stream().map(Found::handle).toList());
		assertEquals(400, selection.unmet().size());
		assertTrue(selection.unmet().stream().allMatch(unmet -> unmet.reason().equals("evil bundles too many different versions of g:a")));
	}

	/** A crafted jar of a few kilobytes can list a thousand. */
	@Test
	void manyLibrariesInAFewVersionsEachTakeLittleMemory() {
		List<Found<String>> copies = new ArrayList<>();
		for (int i = 0; i < 120_000; i++) {
			String source = "m" + i / 1024 + " > " + i;
			copies.add(new Found<>(new NestedJar("g", "a" + i / 2, "[1," + (2_000_000 + i) + ")", "" + (1_000_000 + i), "a.jar"), source, "m" + i / 1024, source));
		}
		assertEquals(60_000, NestedJars.select(copies, new VersionMemory()).chosen().size());
	}
}
