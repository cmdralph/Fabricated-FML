package io.github.cmdralph.fabricatedfml.core.translate;

import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.bundle;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mixinAdding;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mod;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.type;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.uses;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** The same mods give the same files, whatever order they come in and whichever Java virtual machine translates them. */
class DeterminismTest {
	@TempDir
	Path folder;

	/** @param reversed whether everything that has no order of its own is handed over back to front */
	private static void translate(Path mods, Path game, boolean reversed) throws IOException {
		TranslationFixture fixture = new TranslationFixture();
		fixture.fabric.put("other/Helper", type("other/Helper", null, writer -> uses(writer, "help", "game/Level", "open")));
		List<String> extensions = new ArrayList<>(List.of("fabric/First", "fabric/Second", "fabric/Third"));
		if (reversed) Collections.reverse(extensions);
		extensions.forEach(extension -> fixture.tweaks.addInterface("game/Level", extension));
		List<Path> jars;
		try (Stream<Path> files = Files.list(mods)) {
			jars = new ArrayList<>(files.sorted().toList());
		}
		if (reversed) Collections.reverse(jars);
		fixture.launch(game, TestPlatform.parts(false), jars);
	}

	/** Run in a second virtual machine, which orders its immutable sets and maps in its own way. */
	public static void main(String[] args) throws IOException {
		translate(Path.of(args[0]), Path.of(args[1]), true);
	}

	private Path mods() throws IOException {
		Path mods = folder.resolve("mods");
		mod("opener", "", type("opener/Main", "Lapi/Mod;", writer -> uses(writer, "peek", "game/Level", "secret")))
				.text("META-INF/accesstransformer.cfg", "public game.Level secret\npublic-f game.Level *\npublic game.Gone\npublic other.Thing x\n")
				.write(mods.resolve("opener.jar"));
		mod("mixer", "[[mixins]]\nconfig = \"mixer.json\"", mixinAdding("mixer/LevelMixin", "game/Level", "added"),
				mixinAdding("mixer/MissingMixin", "game/Nothing", "gone"))
				.text("mixer.json", "{\"package\": \"mixer\", \"mixins\": [\"LevelMixin\", \"MissingMixin\", \"Absent\"]}")
				.write(mods.resolve("mixer.jar"));
		byte[] library = TestJars.create().bytes("lib/Code.class", type("lib/Code", null, writer -> uses(writer, "run", "game/Level", "gone")))
				.toBytes();
		mod("bundler", "", type("bundler/Main", "Lapi/Mod;", writer -> {
			uses(writer, "one", "absent/First", "x");
			uses(writer, "two", "absent/Second", "y");
			uses(writer, "ask", "other/Helper", "help()V");
		})).text("META-INF/jarjar/metadata.json", bundle("code", "1.0", "code.jar")).bytes("code.jar", library).write(mods.resolve("bundler.jar"));
		mod("broken", "").text("META-INF/accesstransformer.cfg", "nonsense game.Level secret\n").write(mods.resolve("broken.jar"));
		// The same entries in another order than a build tool would write them.
		TestJars.create().bytes("odd/Zeta.class", type("odd/Zeta", null, writer -> uses(writer, "z", "game/Level", "gone")))
				.bytes("odd/Alpha.class", type("odd/Alpha", null, writer -> uses(writer, "a", "game/Level", "lost")))
				.text("odd/damaged.class", "not a class").text(TestPlatform.METADATA, TestPlatform.toml("odd", ""))
				.write(mods.resolve("odd.jar"));
		return mods;
	}

	/** Every translated file and record, by its path in the cache; the index, which tells when each was used, aside. */
	private static Map<String, byte[]> produced(Path game) throws IOException {
		Path cache = game.resolve(".fabricated-fml/cache/v1");
		Map<String, byte[]> files = new TreeMap<>();
		for (String part : List.of("entries", "nested")) {
			try (Stream<Path> found = Files.walk(cache.resolve(part))) {
				for (Path file : found.filter(Files::isRegularFile).toList()) {
					files.put(cache.relativize(file).toString(), Files.readAllBytes(file));
				}
			}
		}
		return files;
	}

	private static void assertSame(Map<String, byte[]> expected, Map<String, byte[]> actual) {
		assertEquals(expected.keySet(), actual.keySet());
		expected.forEach((name, data) -> assertArrayEquals(data, actual.get(name),
				() -> name + ":\n" + new String(data, StandardCharsets.UTF_8) + "\n" + new String(actual.get(name), StandardCharsets.UTF_8)));
	}

	@Test
	void anotherOrderGivesTheSameBytes() throws IOException {
		Path mods = mods();
		translate(mods, folder.resolve("first"), false);
		translate(mods, folder.resolve("second"), true);
		Map<String, byte[]> first = produced(folder.resolve("first"));
		assertTrue(first.keySet().stream().anyMatch(name -> name.endsWith("overlay.jar")), first.keySet().toString());
		assertTrue(first.keySet().stream().anyMatch(name -> name.startsWith("nested")), first.keySet().toString());
		assertSame(first, produced(folder.resolve("second")));
	}

	/** Another salt for what the collections leave unordered, another time zone for the jars' time stamps, another language. */
	@Test
	void anotherVirtualMachineGivesTheSameBytes() throws Exception {
		Path mods = mods();
		translate(mods, folder.resolve("here"), false);
		Path log = folder.resolve("there.log");
		Process there = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Duser.timezone=Pacific/Kiritimati",
				"-Duser.language=tr", "-Duser.country=TR", "-XX:ActiveProcessorCount=1", "-cp", System.getProperty("java.class.path"),
				DeterminismTest.class.getName(), mods.toString(), folder.resolve("there").toString())
				.redirectErrorStream(true).redirectOutput(log.toFile()).start();
		assertTrue(there.waitFor(2, TimeUnit.MINUTES), "the other virtual machine is still running");
		assertEquals(0, there.exitValue(), Files.readString(log));
		assertSame(produced(folder.resolve("here")), produced(folder.resolve("there")));
	}
}
