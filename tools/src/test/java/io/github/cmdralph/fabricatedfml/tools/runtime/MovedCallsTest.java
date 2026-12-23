package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.tools.patches.MethodRecipes;
import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

class MovedCallsTest {
	private static final String WORLD = """
			package g;
			public class World {
				public int height(int x) { return x; }
				%s
			}
			""";
	private static final String WALKER = """
			package g;
			public class Walker {
				public int walk(World world) { %s }
			}
			""";
	private static final Map<String, byte[]> GAME = game("return world.height(1);");

	private static Map<String, byte[]> game(String walk) {
		return Compiled.compile(Map.of("g/World", WORLD.formatted(""), "g/Walker", WALKER.formatted(walk)), Map.of());
	}

	private static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.EXPAND_FRAMES);
		return node;
	}

	private static MethodNode method(ClassNode node, String name) {
		return node.methods.stream().filter(method -> (method.name + method.desc).startsWith(name)).findFirst().orElseThrow();
	}

	/** What is found where the platform adds a method to the world and has the walker do this. */
	private static Map<String, Set<String>> found(Map<String, byte[]> game, String added, String walk) throws Exception {
		Map<String, byte[]> patched = Compiled.compile(Map.of("g/World", WORLD.formatted(added), "g/Walker", WALKER.formatted(walk)), Map.of());
		ClassNode world = node(game.get("g/World.class"));
		ClassNode walker = node(game.get("g/Walker.class"));
		Map<String, byte[]> files = new TreeMap<>();
		files.put(ClassRecipes.MEMBERS + "g/World" + ClassRecipes.SUFFIX,
				ClassRecipes.write(world, List.of(method(node(patched.get("g/World.class")), "height(IZ)")), List.of()));
		files.put(ClassRecipes.HOOKS + "g/Walker" + ClassRecipes.SUFFIX, ClassRecipes.write(walker,
				List.of(MethodRecipes.write("g/Walker", method(walker, "walk"), method(node(patched.get("g/Walker.class")), "walk"))), List.of()));
		return new MovedCalls(files, name -> game.get(name + ".class"), name -> null).find();
	}

	@Test
	void findsTheMethodAHookNoLongerCalls() throws Exception {
		assertEquals(Map.of("g/World#height(I)I", Set.of("g/Walker#walk(Lg/World;)I")),
				found(GAME, "public int height(int x, boolean deep) { return -x; }", "return world.height(1, true);"));
	}

	@Test
	void findsItBehindALambda() throws Exception {
		assertEquals(Set.of("g/World#height(I)I"), found(game("return java.util.stream.IntStream.of(1).map(x -> world.height(x)).sum();"),
				"public int height(int x, boolean deep) { return -x; }", "return world.height(1, true);").keySet());
	}

	@Test
	void saysNothingWhereTheOldOneStillRuns() throws Exception {
		assertEquals(Map.of(), found(GAME, "public int height(int x, boolean deep) { return height(x) - 1; }", "return world.height(1, true);"));
		assertEquals(Map.of(), found(GAME, "public int height(int x, boolean deep) { return -x; }", "return world.height(1) + world.height(1, true);"));
		assertEquals(Map.of(), found(GAME, "public int height(int x, boolean deep) { return -x; }", "return 0;"));
	}
}
