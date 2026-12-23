package io.github.cmdralph.fabricatedfml.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.bridge.LoaderBridge.Addition;

class ClassPathTest {
	private static final Addition RUNTIME = new Addition("runtime", List.of(Path.of("runtime.jar")));

	private static List<Path> paths(String... names) {
		return Stream.of(names).map(Path::of).toList();
	}

	/** The jars in the order Fabric Loader puts them on the class path. */
	private static List<Path> classPath(List<Addition> additions) {
		return additions.stream().flatMap(addition -> addition.jars().stream()).distinct().toList();
	}

	@Test
	void theModsComeBeforeTheLibrariesAndTheChecksReadTheJarsInThatOrder() {
		List<ClassPath.Mod> mods = List.of(new ClassPath.Mod(Path.of("a-overlay.jar"), Path.of("a.jar"), List.of("one", "two")),
				new ClassPath.Mod(null, Path.of("b.jar"), List.of("three")));
		List<Path> libraries = paths("klf-overlay.jar", "klf.jar", "stdlib.jar");
		List<Addition> additions = ClassPath.additions(RUNTIME, mods, "libraries", libraries);
		assertEquals(paths("runtime.jar", "a-overlay.jar", "a.jar", "b.jar", "klf-overlay.jar", "klf.jar", "stdlib.jar"), classPath(additions));
		assertEquals(classPath(additions).subList(1, classPath(additions).size()), ClassPath.jars(mods, libraries));
		assertEquals(List.of("runtime", "one", "two", "three", "libraries"), additions.stream().map(Addition::metadata).toList());
	}

	@Test
	void withoutLibrariesThereIsNoModForThem() {
		List<ClassPath.Mod> mods = List.of(new ClassPath.Mod(null, Path.of("a.jar"), List.of("one")));
		assertEquals(List.of("runtime", "one"), ClassPath.additions(RUNTIME, mods, null, List.of()).stream().map(Addition::metadata).toList());
	}
}
