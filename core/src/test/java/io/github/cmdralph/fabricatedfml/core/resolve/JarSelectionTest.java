package io.github.cmdralph.fabricatedfml.core.resolve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.metadata.Dialect;
import io.github.cmdralph.fabricatedfml.core.nested.NestedJar;

class JarSelectionTest {
	private static JarTree library(String module) {
		return JarTree.library(module + ".jar", module, null, false);
	}

	/** A jar that bundles one version of the library {@code g:artifact}, which it asks for in {@code range}. */
	private static JarTree bundling(String name, String artifact, String range, String version, String module) {
		JarTree jar = library(name);
		jar.bundle(new NestedJar("g", artifact, range, version, "META-INF/jarjar/" + artifact + ".jar"), library(module));
		return jar;
	}

	private static List<String> selected(JarTree... files) {
		return JarSelection.select(List.of(files), Dialect.NEOFORGE).stream().map(JarTree::id).sorted().toList();
	}

	@Test
	void oneCopyOfALibraryThatFitsEveryRangeIsTaken() {
		assertEquals(List.of("two"), selected(bundling("a", "x", "[1,3)", "1.0", "one"), bundling("b", "x", "[2,)", "2.0", "two")));
		// A single copy is taken whatever its range says.
		assertEquals(List.of("one"), selected(bundling("a", "x", "[5,)", "1.0", "one")));
	}

	/** Where FML finds no version, it doesn't start at all, so nothing here depends on where such a library stands. */
	@Test
	void whereNoVersionFitsNoneIsTaken() {
		assertEquals(List.of(), selected(bundling("a", "x", "[1,2)", "1.0", "one"), bundling("b", "x", "[2,)", "2.0", "two")));
		// FML takes a version without brackets for a wish, and no wish for a range.
		assertEquals(List.of(), selected(bundling("a", "x", "1.0", "1.0", "one"), bundling("b", "x", "[1,)", "2.0", "two")));
		assertEquals(List.of(), selected(bundling("a", "x", "[9,)", "1.0", "one"), bundling("b", "x", "[9,)", "2.0", "two")));
	}

	/** FML tells the jars it adds apart by their mods or module names, not by their artifacts. */
	@Test
	void whatIsThereAlreadyIsNotAddedAgain() {
		assertEquals(List.of("same"), selected(bundling("a", "x", "[1,)", "1.0", "same"), bundling("b", "y", "[1,)", "1.0", "same")));
		assertEquals(List.of(), selected(bundling("a", "x", "[1,)", "1.0", "there"), library("there")));
	}

	@Test
	void jarsBundledInBundledJarsCount() {
		JarTree outer = library("outer");
		outer.bundle(new NestedJar("g", "middle", "[1,)", "1.0", "middle.jar"), bundling("middle", "inner", "[1,)", "1.0", "inner"));
		assertEquals(List.of("inner", "middle"), selected(outer));
	}

	/** Every string here has the same hash, and so have the entries made of them. */
	@Test
	void aThousandEntriesOfOneHashDoNotTakeLong() {
		List<String> alike = Stream.iterate(List.of(""), shorter -> shorter.stream().flatMap(one -> Stream.of(one + "Aa", one + "BB")).toList())
				.skip(10).findFirst().orElseThrow();
		JarTree many = library("many");
		for (String artifact : alike) many.bundle(new NestedJar("g", artifact, "[1,)", "1.0", "a.jar"), library("m" + artifact));
		JarTree copies = library("copies");
		for (int i = 0; i < alike.size(); i++) {
			// One library in as many versions, whose ranges each leave a part out.
			copies.bundle(new NestedJar("g", "one", "(," + (10_000 + i) + "),(" + (10_000 + i) + ",)", "" + i, "a" + i + ".jar"), library("c" + i));
		}
		List<JarTree> files = List.of(many, copies);
		assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
			// The ranges leave out more and more, until they have more parts than any library's: then none is taken.
			for (int i = 0; i < 20; i++) assertEquals(alike.size(), JarSelection.select(files, Dialect.NEOFORGE).size());
		});
	}
}
