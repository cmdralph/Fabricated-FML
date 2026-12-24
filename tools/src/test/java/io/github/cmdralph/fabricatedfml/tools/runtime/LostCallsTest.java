package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.patches.HookRules;
import io.github.cmdralph.fabricatedfml.tools.patches.MethodRecipes;
import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

class LostCallsTest {
	private static final String EVENTS = "net/neoforged/neoforge/Events";
	private static final String ANVIL = "net/minecraft/Anvil";
	private static final Map<String, String> PLATFORM = Map.of(EVENTS, """
			package net.neoforged.neoforge;
			public class Events {
				public static int before(int x) { return x; }
				public static int after(int x) { return x; }
			}
			""");
	private static final Map<String, byte[]> GAME = game("return x;", "return x;");
	private static final Map<String, byte[]> PATCHED = game("return Events.before(x);",
			"return java.util.stream.IntStream.of(x).map(y -> Events.after(y)).sum();");

	private static Map<String, byte[]> game(String create, String take) {
		Map<String, String> sources = new TreeMap<>(PLATFORM);
		sources.put(ANVIL, """
				package net.minecraft;
				import net.neoforged.neoforge.Events;
				public class Anvil {
					public int create(int x) { %s }
					public int take(int x) { %s }
				}
				""".formatted(create, take));
		return Compiled.compile(sources, Map.of());
	}

	private static MethodNode method(Map<String, byte[]> classes, String name) {
		return MovedCalls.node(classes.get(ANVIL + ".class")).methods.stream().filter(one -> one.name.equals(name)).findFirst().orElseThrow();
	}

	/** The runtime library with a hook of these methods. */
	private static Map<String, byte[]> library(String... hooks) throws Exception {
		ClassNode anvil = MovedCalls.node(GAME.get(ANVIL + ".class"));
		Map<String, byte[]> files = new TreeMap<>();
		if (hooks.length == 0) return files;
		List<MethodNode> recipes = new ArrayList<>();
		for (String name : hooks) recipes.add(MethodRecipes.write(ANVIL, method(GAME, name), method(PATCHED, name)));
		files.put(ClassRecipes.HOOKS + ANVIL + ClassRecipes.SUFFIX, ClassRecipes.write(anvil, recipes, List.of()));
		return files;
	}

	private static Map<String, Set<String>> lost(Map<String, byte[]> library, String rules) throws Exception {
		return LostCalls.find(library, PATCHED, GAME, HookRules.parse(rules, "26.3"), "net/neoforged/");
	}

	@Test
	void findsWhatNeitherAHookNorOurCodeCalls() throws Exception {
		assertEquals(Map.of(ANVIL + "#create(I)I", Set.of(EVENTS + "#before(I)I"), ANVIL + "#take(I)I", Set.of(EVENTS + "#after(I)I")),
				lost(library(), ""));
		assertEquals(Set.of(ANVIL + "#take(I)I"), lost(library("create"), "").keySet());
	}

	/** The game and the platform's version of a class that has this for its body. */
	private static Map<String, Set<String>> lost(String before, String after) throws Exception {
		String type = "package net.minecraft; public class Sword { %s }";
		return LostCalls.find(Map.of(), Compiled.compile(Map.of("net/minecraft/Sword", type.formatted(after)), Map.of()),
				Compiled.compile(Map.of("net/minecraft/Sword", type.formatted(before)), Map.of()), HookRules.parse("", "26.3"), "net/neoforged/");
	}

	@Test
	void findsCallsOfWhatThePlatformAddsToTheGame() throws Exception {
		String swing = "public int swing() { return %s; } public int power() { return 1; } ";
		assertEquals(Map.of("net/minecraft/Sword#swing()I", Set.of("net/minecraft/Sword#power(I)I")),
				lost(swing.formatted("power()"), swing.formatted("power(2)") + "public int power(int by) { return by; }"));
		assertEquals(Map.of(), lost(swing.formatted("0"), swing.formatted("power() + hashCode() + \"a\".length()")));
	}

	@Test
	void whatTheCompilerMakesIsNoLoss() throws Exception {
		String swing = "public Object swing(int x, int y) { return new Object() { int z = %s; }; }";
		assertEquals(Map.of(), lost(swing.formatted("x"), swing.formatted("x + y")));
	}

	@Test
	void ourOwnCodeAndRedirectsMakeUpForIt() throws Exception {
		Map<String, String> sources = new TreeMap<>(PLATFORM);
		sources.put("io/github/cmdralph/Ours", "package io.github.cmdralph; class Ours { int x = net.neoforged.neoforge.Events.before(1); }");
		assertEquals(Set.of(ANVIL + "#take(I)I"), lost(Compiled.compile(sources, Map.of()), "").keySet());
		assertEquals(Set.of(ANVIL + "#create(I)I"), lost(library(), "redirect " + EVENTS + ".after(I)I io/github/Ours.after").keySet());
	}

	/** Code of ours, and a method that is there with other code than the platform's, may leave it to one that the platform adds. */
	@Test
	void whatAnAddedMethodCallsIsNotLost() throws Exception {
		Map<String, String> sources = new TreeMap<>(PLATFORM);
		sources.put(ANVIL, """
				package net.minecraft;
				import net.neoforged.neoforge.Events;
				public class Anvil {
					public int create(int x) { return x; }
					public int take(int x) { return x; }
					public int forge(int x) { return strike(x); }
					public int strike(int x) { return Events.before(x); }
				}
				""");
		sources.put("io/github/cmdralph/Ours", "package io.github.cmdralph; class Ours { int x = new net.minecraft.Anvil().forge(1); }");
		Map<String, byte[]> compiled = Compiled.compile(sources, Map.of());
		Map<String, byte[]> library = library();
		library.put("io/github/cmdralph/Ours.class", compiled.get("io/github/cmdralph/Ours.class"));
		assertEquals(Set.of(ANVIL + "#create(I)I", ANVIL + "#take(I)I"), lost(library, "").keySet());

		library.put(ClassRecipes.MEMBERS + ANVIL + ClassRecipes.SUFFIX, ClassRecipes.write(MovedCalls.node(GAME.get(ANVIL + ".class")),
				List.of(method(compiled, "forge"), method(compiled, "strike")), List.of()));
		assertEquals(Set.of(ANVIL + "#take(I)I"), lost(library, "").keySet());

		library = library("create");
		sources.put(ANVIL, sources.get(ANVIL).replace("create(int x) { return x;", "create(int x) { return forge(x);"));
		Map<String, byte[]> leaving = Compiled.compile(sources, Map.of());
		library.put(ClassRecipes.HOOKS + ANVIL + ClassRecipes.SUFFIX, ClassRecipes.write(MovedCalls.node(GAME.get(ANVIL + ".class")),
				List.of(method(leaving, "create")), List.of()));
		assertEquals(Set.of(ANVIL + "#create(I)I", ANVIL + "#take(I)I"), lost(library, "").keySet());
		library.put(ClassRecipes.MEMBERS + ANVIL + ClassRecipes.SUFFIX, ClassRecipes.write(MovedCalls.node(GAME.get(ANVIL + ".class")),
				List.of(method(compiled, "forge"), method(compiled, "strike")), List.of()));
		assertEquals(Set.of(ANVIL + "#take(I)I"), lost(library, "").keySet());
	}

	@Test
	void theCallsOfForgeAreThoseOfItsPackage() throws Exception {
		Map<String, String> sources = new TreeMap<>(Map.of("net/minecraftforge/Events", """
				package net.minecraftforge;
				public class Events { public static int before(int x) { return x; } }
				"""));
		String sword = "package net.minecraft; public class Sword { public int swing(int x) { return %s; } }";
		sources.put("net/minecraft/Sword", sword.formatted("net.minecraftforge.Events.before(x)"));
		Map<String, byte[]> patched = Compiled.compile(sources, Map.of());
		sources.put("net/minecraft/Sword", sword.formatted("x"));
		Map<String, byte[]> game = Compiled.compile(sources, Map.of());

		assertEquals(Map.of("net/minecraft/Sword#swing(I)I", Set.of("net/minecraftforge/Events#before(I)I")),
				LostCalls.find(Map.of(), patched, game, HookRules.parse("", "1.20.1"), LostCalls.code("forge")));
		assertEquals(Map.of(), LostCalls.find(Map.of(), patched, game, HookRules.parse("", "1.20.1"), LostCalls.code("neoforge")));
		assertThrows(IllegalArgumentException.class, () -> LostCalls.code("fabric"));
	}

	@Test
	void eachLossNeedsAReasonAndEachReasonALoss() throws Exception {
		Map<String, Set<String>> lost = lost(library(), "");
		assertEquals(List.of(), LostCalls.unexplained(lost, Set.of(), List.of("# why", ANVIL + "#create # so", EVENTS + ".after"), "26.3"));
		assertEquals(List.of(), LostCalls.unexplained(lost, Set.of(), List.of("net/minecraft/"), "26.3"));
		assertEquals(List.of(ANVIL + "#take(I)I: " + EVENTS + ".after", "nothing is lost by " + ANVIL + "#tak"),
				LostCalls.unexplained(lost, Set.of(), List.of(ANVIL + "#create", ANVIL + "#tak"), "26.3"));
	}

	@Test
	void aMissingMemberNeedsAReasonToo() {
		Set<String> missing = Set.of(ANVIL + "#<init>(I)V");
		assertEquals(List.of(ANVIL + "#<init>(I)V is missing"), LostCalls.unexplained(Map.of(), missing, List.of(), "26.3"));
		assertEquals(List.of(), LostCalls.unexplained(Map.of(), missing, List.of(ANVIL + ".<init>"), "26.3"));
		assertEquals(List.of(), LostCalls.unexplained(Map.of(), missing, List.of(ANVIL.substring(0, ANVIL.lastIndexOf('/') + 1)), "26.3"));
	}

	@Test
	void aReasonMayHoldForSomeVersionsOnly() throws Exception {
		Map<String, Set<String>> lost = lost(library("create"), "");
		assertEquals(List.of(), LostCalls.unexplained(lost, Set.of(), List.of("[26.3-26.4] " + ANVIL + "#take", "[26.1-26.2] " + ANVIL + "#create"), "26.3"));
		assertEquals(1, LostCalls.unexplained(lost, Set.of(), List.of("[26.1-26.2] " + ANVIL + "#take"), "26.3").size());
		assertThrows(IllegalArgumentException.class, () -> LostCalls.unexplained(lost, Set.of(), List.of("[26.1] " + ANVIL + "#take"), "26.3"));
		assertThrows(IllegalArgumentException.class, () -> LostCalls.unexplained(lost, Set.of(), List.of("lost " + ANVIL + "#take"), "26.3"));
	}
}
