package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

/** What the stubs of a build carry where the compiler's game has neither the tweaker's changes nor the platform's shapes. */
class ReshapedTest {
	private static final Map<String, byte[]> GAME = Compiled.compile(Map.of("net/minecraft/Base", """
			package net.minecraft;
			public class Base {}
			""", "net/minecraft/Thing", """
			package net.minecraft;
			public class Thing extends Base implements Comparable<Thing> {
				private final int count = 0;
				private void poke() {}
				public int compareTo(Thing other) { return 0; }
				private static class Part {}
			}
			"""), Map.of());
	private static final Map<String, String> FORGE = Map.of("net/minecraftforge/Capable", """
			package net.minecraftforge;
			public interface Capable {}
			""", "net/minecraftforge/Provider", """
			package net.minecraftforge;
			public class Provider<T> extends net.minecraft.Base implements Capable {
				public T self() { return null; }
			}
			""", "net/minecraftforge/Extension", """
			package net.minecraftforge;
			public interface Extension<T> {
				default T extended() { return null; }
			}
			""");
	private static final Map<String, byte[]> PLATFORM = platform();
	private static final Map<String, byte[]> PATCHED = patched();
	private static final String TWEAKS = """
			classTweaker\tv1\tintermediary
			accessible\tclass\tnet/minecraft/Thing$Part
			accessible\tfield\tnet/minecraft/Thing\tcount\tI
			accessible\tmethod\tnet/minecraft/Thing\tpoke\t()V
			mutable\tfield\tnet/minecraft/Thing\tcount\tI
			inject-interface\tnet/minecraft/Thing\tnet/minecraftforge/Extension<Lnet/minecraft/Thing;>
			""";
	private static final ClassShapes SHAPES = new ClassShapes(Map.of("net/minecraft/Thing", "net/minecraftforge/Provider"), Set.of(), Map.of(),
			Map.of());

	private static Map<String, byte[]> platform() {
		Map<String, byte[]> compiled = new TreeMap<>(Compiled.compile(FORGE, GAME));
		compiled.keySet().removeIf(path -> !path.startsWith("net/minecraftforge/"));
		return compiled;
	}

	private static Map<String, byte[]> patched() {
		Map<String, byte[]> against = new TreeMap<>(GAME);
		against.putAll(PLATFORM);
		against.remove("net/minecraft/Thing.class");
		return Compiled.compile(Map.of("net/minecraft/Thing", """
				package net.minecraft;
				public class Thing extends net.minecraftforge.Provider<Thing>
						implements Comparable<Thing>, net.minecraftforge.Extension<Thing> {
					public int compareTo(Thing other) { return 0; }
				}
				"""), against);
	}

	private static Map<String, byte[]> stubs(String tweaks, ClassShapes shapes, Map<String, byte[]> platform) {
		return CompileStubs.stubs(Map.of(), Map.of(), Map.of(), GAME, new Reshaped(tweaks, shapes, PATCHED, platform));
	}

	/** Compiles code of ours as the build does, with the stubs ahead of the game. */
	@Test
	void theStubsLetOurCodeUseWhatTheTweakerAndTheShapesGiveTheGame() {
		Map<String, byte[]> stubs = stubs(TWEAKS, SHAPES, PLATFORM);
		assertEquals(Set.of("net/minecraft/Thing.class", "net/minecraft/Thing$Part.class", "net/minecraftforge/Capable.class",
				"net/minecraftforge/Extension.class", "net/minecraftforge/Provider.class"), stubs.keySet());
		Map<String, byte[]> classPath = new TreeMap<>(GAME);
		classPath.putAll(stubs);

		Compiled.compile(Map.of("ours/Ours", """
				package ours;
				import net.minecraft.Thing;
				class Ours {
					Object use(Thing thing) {
						thing.count = 1;
						thing.poke();
						Thing self = thing.self();
						Thing extended = thing.extended();
						net.minecraftforge.Provider<Thing> provider = thing;
						net.minecraftforge.Capable capable = thing;
						Comparable<Thing> comparable = thing;
						return (Thing.Part) null;
					}
				}
				"""), classPath);
	}

	/** A platform class that the class path has is left to it. */
	@Test
	void thePlatformClassesOfTheClassPathAreNotStubbed() {
		Map<String, byte[]> game = new TreeMap<>(GAME);
		game.putAll(PLATFORM);

		Set<String> stubs = CompileStubs.stubs(Map.of(), Map.of(), Map.of(), game, new Reshaped(TWEAKS, SHAPES, PATCHED, Map.of())).keySet();

		assertEquals(Set.of("net/minecraft/Thing.class", "net/minecraft/Thing$Part.class"), stubs);
	}

	@Test
	void aClassThatNeitherTheGameNorThePlatformHasFails() {
		String unknown = "classTweaker\tv1\tintermediary\naccessible\tclass\tnet/minecraft/Gone\n";
		assertTrue(assertThrows(IllegalStateException.class, () -> stubs(unknown, SHAPES, PLATFORM)).getMessage().contains("net/minecraft/Gone"));

		assertTrue(assertThrows(IllegalStateException.class, () -> stubs(TWEAKS, SHAPES, Map.of())).getMessage().contains("net/minecraftforge/"));
	}

	@Test
	void aSignatureIsTakenApartIntoItsSupertypes() {
		assertEquals(List.of("", "Ljava/lang/Object;", "La/B<La/C;>.D;"), ClassSignature.parts("Ljava/lang/Object;La/B<La/C;>.D;"));
		List<String> parts = ClassSignature.parts("<T:Ljava/lang/Comparable<TT;>;>La/Outer<TT;>.Inner;La/I<TT;>;");
		assertEquals(List.of("<T:Ljava/lang/Comparable<TT;>;>", "La/Outer<TT;>.Inner;", "La/I<TT;>;"), parts);
		assertEquals("La/Outer<TT;>.Inner;", ClassSignature.of(parts, "a/Outer$Inner"));
		assertEquals(null, ClassSignature.of(parts, "a/Other"));
	}
}
