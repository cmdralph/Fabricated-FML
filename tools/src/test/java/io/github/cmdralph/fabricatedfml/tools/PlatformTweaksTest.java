package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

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
		return PlatformTweaks.read(VANILLA, Fixtures.platformJar(Map.of(), transformer, interfaces));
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

	@Test
	void rejectsAPlatformJarItCannotRead() {
		assertThrows(MetadataException.class, () -> PlatformTweaks.read(VANILLA, Map.of()));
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
