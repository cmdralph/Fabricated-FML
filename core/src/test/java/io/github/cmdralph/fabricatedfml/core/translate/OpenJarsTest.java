package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class OpenJarsTest {
	private static final String VERSIONED = "Manifest-Version: 1.0\nMulti-Release: true\n\n";

	@Test
	void aFileComesFromTheFirstJarInWhichJavaFindsIt(@TempDir Path folder) throws Exception {
		Path late = TestJars.create().text("META-INF/MANIFEST.MF", VERSIONED).text("META-INF/versions/99/a.json", "late").write(folder.resolve("late.jar"));
		Path first = TestJars.create().text("META-INF/MANIFEST.MF", VERSIONED).text("a.json", "own").text("META-INF/versions/9/a.json", "nine")
				.write(folder.resolve("first.jar"));
		Path second = TestJars.create().text("a.json", "second").text("b.json", "b").write(folder.resolve("second.jar"));
		List<Path> all = List.of(late, first, second);
		try (JarPool pool = new JarPool(); URLClassLoader java = new URLClassLoader(new URL[] {url(late), url(first), url(second)}, null)) {
			OpenJars jars = new OpenJars(all, pool);
			for (String name : List.of("a.json", "b.json")) {
				assertArrayEquals(java.getResourceAsStream(name).readAllBytes(), jars.file(name, all), name);
			}
			assertEquals("second", new String(jars.file("a.json", List.of(second, first)), StandardCharsets.UTF_8));
			assertNull(jars.file("c.json", all));
			assertNull(jars.file("a.json", List.of(folder.resolve("absent.jar"))));
		}
	}

	/** Nobody can say what is in it, so nothing is like it. */
	@Test
	void aFileThatCantBeReadIsThereAllTheSame(@TempDir Path folder) throws Exception {
		Path jar = TestJars.create().text("a.json", "0123456789").write(folder.resolve("damaged.jar"));
		byte[] data = Files.readAllBytes(jar);
		int name = new String(data, StandardCharsets.ISO_8859_1).indexOf("a.json");
		data[name + "a.json".length()] = -1; // a kind of block that there isn't
		Files.write(jar, data);
		try (JarPool pool = new JarPool()) {
			assertArrayEquals(new byte[0], new OpenJars(List.of(jar), pool).file("a.json", List.of(jar)));
		}
	}

	private static URL url(Path jar) throws Exception {
		return jar.toUri().toURL();
	}
}
