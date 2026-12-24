package io.github.cmdralph.fabricatedfml.tools.patches;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.patch.Recipe;

/** The table of local variables a recipe makes. */
class RecipeVariablesTest {
	@TempDir
	Path folder;

	private static Built built() {
		return new Built().add("net/neoforged/Hook", """
				package net.neoforged;
				public class Hook {
					public static int twice(int a) { return a * 2; }
					public static int larger(int a, int b) { return 100; }
					public static void seen() { }
				}
				""");
	}

	/**
	 * Mixin asks for a variable by its name, or counts those of a type, wherever a mixin's point is, which may be in what the
	 * platform adds. The platform's table says what is there; the game's names come from the game's class.
	 */
	@Test
	void theGamesVariablesAreThereOverWhatThePlatformAdds() throws Exception {
		Built built = built().add("net/minecraft/Named", """
				package net.minecraft;
				import net.neoforged.Hook;
				public class Named {
					private final int base = 4;
					public int run(int first) {
				-		boolean large = first > base;
				+		boolean large = Hook.larger(first, base) > base;
				+		Hook.seen();
						int result = large ? first : base;
						{
							int inner = result * 3;
							result += inner;
				+			boolean added = Hook.twice(first) > 2;
				+			if (added) Hook.seen();
						}
						return result;
					}
					public static int call(int first) { return new Named().run(first); }
				}
				""").generate(folder);

		assertEquals(36, built.call("net/minecraft/Named", "call", 9));
		assertEquals(tables(built.platforms("net/minecraft/Named"), "run"), tables(built.cooked("net/minecraft/Named"), "run"));
		// The one name of the platform's own is written; the game's are only referred to, and only where its table isn't
		// enough: for the one whose block the platform's code ends.
		assertEquals(List.of("added"), names(built, "net/minecraft/Named", "run(I)I"));
		assertEquals(2, table(built, "net/minecraft/Named", "run(I)I").size());
	}

	/** Code that moved to a method of the platform's own comes from the game's, and so do its variables' names. */
	@Test
	void theVariablesOfMovedCodeAreNamedByTheGamesMethod() throws Exception {
		Built built = built().add("net/minecraft/Longer", """
				package net.minecraft;
				import net.neoforged.Hook;
				public class Longer {
					public static int run(int amount) {
				-		int sum = amount * 3 + amount / 2;
				-		if (sum > amount) sum -= (amount ^ 5) - (amount & 7);
				-		return sum * 2 + amount;
				+		return run(amount, 0);
					}
				+	public static int run(int amount, int times) {
				+		int sum = amount * 3 + amount / 2;
				+		if (sum > amount) sum -= (amount ^ 5) - (amount & 7);
				+		times += Hook.twice(sum);
				+		return sum * 2 + amount;
				+	}
				}
				""").generate(folder);

		assertEquals(38, built.call("net/minecraft/Longer", "run", 8));
		assertTrue(Arrays.stream(method(built, "net/minecraft/Longer", "run(II)I").instructions.toArray())
						.anyMatch(insn -> insn instanceof InvokeDynamicInsnNode copy && Recipe.isCopy(copy) && copy.bsmArgs[0].equals("run(I)I")));
		assertEquals(tables(built.platforms("net/minecraft/Longer"), "run"), tables(built.cooked("net/minecraft/Longer"), "run"));
		assertEquals(List.of("times"), names(built, "net/minecraft/Longer", "run(II)I"));
	}

	/**
	 * What a frame doesn't say is gone, Mixin goes on naming while a later slot is in use. A variable that is read no more has
	 * to lose its slot to another as in the platform's method, or a mixin gets the first loop's {@code id} in the second.
	 */
	@Test
	void theVariablesOfANewMethodAreWhereThePlatformHasThem() throws Exception {
		Built built = built().add("net/minecraft/Looping", """
				package net.minecraft;
				import net.neoforged.Hook;
				public class Looping {
					public static int run(int[] all, int start) {
						int sum = start;
						for (int one : all) {
							int id = one * 7 + sum;
							sum += id % 5;
						}
						return sum;
					}
				+	public static int run(int[] all, int start, int more) {
				+		int seen = Hook.twice(more);
				+		int sum = start;
				+		for (int one : all) {
				+			int id = one * 7 + sum;
				+			sum += id % 5;
				+		}
				+		Hook.seen();
				+		for (int other : all) {
				+			long wide = other * 3L;
				+			int id = other * 7 + sum;
				+			sum += id % 5 + (int) wide;
				+		}
				+		return sum + seen;
				+	}
				}
				""").generate(folder);

		MethodNode recipe = method(built, "net/minecraft/Looping", "run([III)I");
		assertTrue(Arrays.stream(recipe.instructions.toArray()).anyMatch(insn -> insn instanceof InvokeDynamicInsnNode copy && Recipe.isCopy(copy)
				&& (int) copy.bsmArgs[2] - (int) copy.bsmArgs[1] > 5), "it isn't copied");
		assertEquals(slots(built.platforms("net/minecraft/Looping")), slots(built.cooked("net/minecraft/Looping")));
		assertEquals(tables(built.platforms("net/minecraft/Looping"), "run"), tables(built.cooked("net/minecraft/Looping"), "run"));
	}

	private static List<Integer> slots(ClassNode type) {
		MethodNode method = type.methods.stream().filter(one -> one.desc.equals("([III)I")).findFirst().orElseThrow();
		return Arrays.stream(method.instructions.toArray()).filter(VarInsnNode.class::isInstance).map(insn -> ((VarInsnNode) insn).var).toList();
	}

	/** The names that a method's recipe writes itself; a reference to the game's table is none. */
	private static List<String> names(Built built, String type, String method) {
		return table(built, type, method).stream().map(variable -> variable.name).filter(name -> Character.isJavaIdentifierStart(name.charAt(0)))
				.toList();
	}

	private static List<LocalVariableNode> table(Built built, String type, String method) {
		return method(built, type, method).localVariables;
	}

	private static MethodNode method(Built built, String type, String method) {
		return built.recipe(type).methods.stream().filter(one -> (one.name + one.desc).equals(method)).findFirst().orElseThrow();
	}

	/** For each method of a name, and each of its instructions and frames, the variables its table has there. */
	private static Map<String, List<Set<String>>> tables(ClassNode type, String name) {
		Map<String, List<Set<String>>> tables = new TreeMap<>();
		for (MethodNode method : type.methods) {
			if (!method.name.equals(name)) continue;
			Stream<AbstractInsnNode> points = Arrays.stream(method.instructions.toArray())
					.filter(insn -> insn.getOpcode() >= 0 || insn instanceof FrameNode);
			tables.put(method.desc, points.<Set<String>>map(insn -> {
				int at = method.instructions.indexOf(insn);
				return method.localVariables.stream()
						.filter(one -> method.instructions.indexOf(one.start) < at && at < method.instructions.indexOf(one.end))
						.map(one -> one.index + " " + one.name + " " + one.desc + " " + one.signature).collect(Collectors.toCollection(TreeSet::new));
			}).toList());
		}
		return tables;
	}
}
