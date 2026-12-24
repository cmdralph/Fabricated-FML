package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.archive.DeterministicJarWriter;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

class PlatformTweaksTest {
	private static final Map<String, byte[]> VANILLA = new Fixtures().add("net/minecraft/t/Tag", """
			package net.minecraft.t;
			public class Tag<T> {
				private int count;
			}
			""").add("net/minecraft/t/Key", """
			package net.minecraft.t;
			public class Key {}
			""").vanilla();

	private static PlatformTweaks.Result read(String transformer, String interfaces) throws IOException, MetadataException {
		return PlatformTweaks.read(PlatformKind.NEOFORGE, VANILLA, Map.of(), Fixtures.platformJar(Map.of(), transformer, interfaces));
	}

	@Test
	void writesAccessAndInterfacesAsAClassTweaker() throws IOException, MetadataException {
		PlatformTweaks.Result result = read("public net.minecraft.t.Tag count\n", """
				{"net/minecraft/t/Tag": ["net/neoforged/t/Ext<T>", "java/lang/Comparable<Key<?>>", "net/neoforged/t/Plain"]}
				""");
		String text = result.tweaks().write("official");
		assertTrue(text.startsWith("classTweaker\tv1\tofficial\n"), text);
		assertTrue(text.contains("accessible\tfield\tnet/minecraft/t/Tag\tcount\tI"), text);
		assertTrue(text.contains("inject-interface\tnet/minecraft/t/Tag\tnet/neoforged/t/Ext<TT;>"), text);
		assertTrue(text.contains("inject-interface\tnet/minecraft/t/Tag\tjava/lang/Comparable<Lnet/minecraft/t/Key<*>;>"), text);
		assertTrue(text.contains("inject-interface\tnet/minecraft/t/Tag\tnet/neoforged/t/Plain"), text);
		assertEquals(List.of(), result.notes());
		assertEquals(text, read("public net.minecraft.t.Tag count\n", """
				{"net/minecraft/t/Tag": ["net/neoforged/t/Ext<T>", "java/lang/Comparable<Key<?>>", "net/neoforged/t/Plain"]}
				""").tweaks().write("official"));
	}

	@Test
	void notesWhatHasNoEffectOrLess() throws IOException, MetadataException {
		PlatformTweaks.Result result = read("", """
				{"net/minecraft/t/Missing": ["net/neoforged/t/Plain"], "net/minecraft/t/Key": ["net/neoforged/t/Ext<T>"]}
				""");
		String text = result.tweaks().write("official");
		assertTrue(text.contains("inject-interface\tnet/minecraft/t/Key\tnet/neoforged/t/Ext\n"), text);
		assertEquals(2, result.notes().size(), result.notes().toString());
	}

	/** The generators open nothing of their own that they find in here. */
	@Test
	void theFileHasWhatTheGeneratorsTakeToBeOpen(@TempDir Path folder) throws Exception {
		Map<String, byte[]> patched = Fixtures.compile(Map.of("net/minecraft/t/Tag",
				"package net.minecraft.t;\npublic class Tag<T> {\n\tpublic int count;\n}"), Map.of());
		Map<String, byte[]> neoforge = Fixtures.platformJar(Map.of(), "", "{}");
		Path out = folder.resolve("out.classtweaker");

		PlatformTweaks.run(Options.parse(List.of("--vanilla", jar(folder, "vanilla", VANILLA), "--patched", jar(folder, "patched", patched),
				"--neoforge", jar(folder, "neoforge", neoforge), "--out", out.toString()), Set.of("vanilla", "patched", "neoforge", "out")));

		String text = Files.readString(out);
		assertTrue(text.contains("accessible\tfield\tnet/minecraft/t/Tag\tcount\tI"), text);
		Platform platform = new Platform(VANILLA, VANILLA.keySet(), patched, neoforge, folder, method -> false);
		assertEquals(platform.tweaks().write("official"), text);
	}

	private static String jar(Path folder, String name, Map<String, byte[]> files) throws IOException {
		Path jar = folder.resolve(name + ".jar");
		DeterministicJarWriter.write(jar, files);
		return jar.toString();
	}

	@Test
	void rejectsAPlatformJarItCannotRead() {
		assertThrows(MetadataException.class, () -> PlatformTweaks.read(PlatformKind.NEOFORGE, VANILLA, Map.of(), Map.of()));
		assertThrows(MetadataException.class, () -> read("", "not json"));
	}

	@Test
	void writesTypeArgumentsAsASignatureDoes() {
		List<String> classes = List.of("net/minecraft/t/Key", "net/minecraft/u/Twice", "net/minecraft/v/Twice");
		assertEquals("a/B<+Lnet/minecraft/t/Key;[Ljava/lang/String;>",
				InterfaceSignature.of("a/B<? extends Key, String[]>", "net/minecraft/t/Tag", null, classes));
		assertThrows(IllegalArgumentException.class, () -> InterfaceSignature.of("a/B<Twice>", "net/minecraft/t/Tag", null, classes));
		assertThrows(IllegalArgumentException.class, () -> InterfaceSignature.of("a/B<Key", "net/minecraft/t/Tag", null, classes));
	}
}
