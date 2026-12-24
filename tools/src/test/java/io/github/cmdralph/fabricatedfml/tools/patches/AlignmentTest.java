package io.github.cmdralph.fabricatedfml.tools.patches;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.patch.Recipe;
import io.github.cmdralph.fabricatedfml.tools.Fixtures;

/** How two methods are laid over each other when the two games don't call their variables the same. */
class AlignmentTest {
	private static MethodNode method(String body) {
		Map<String, byte[]> classes = new Fixtures().add("Sample", "public class Sample {\n" + body + "\n}\n").vanilla();
		ClassNode node = Games.node(classes.get("Sample.class"), 0);
		return node.methods.stream().filter(method -> method.name.equals("run")).findFirst().orElseThrow();
	}

	private static Alignment align(MethodNode game, MethodNode platform, boolean named) {
		return Alignment.of(game, Handle::toString, platform, Handle::toString, named);
	}

	/** The slots, as the game's and the platform's, of the matched instructions that read or write a variable. */
	private static List<String> variables(MethodNode game, MethodNode platform, Alignment alignment) {
		List<AbstractInsnNode> before = Recipe.code(game);
		List<AbstractInsnNode> after = Recipe.code(platform);
		return IntStream.range(0, after.size())
				.filter(i -> alignment.original[i] >= 0 && after.get(i) instanceof VarInsnNode)
				.mapToObj(i -> ((VarInsnNode) before.get(alignment.original[i])).var + ">" + ((VarInsnNode) after.get(i)).var)
				.distinct().sorted().toList();
	}

	private static final String GAME = """
			static int run(int base) {
				int a = base * 3;
				int b = base + 7;
				System.out.println(a);
				System.out.println(b);
				return a - b;
			}
			""";

	@Test
	void variablesAreToldApartByWhereTheyAreUsed() {
		MethodNode game = method(GAME);
		// Other names, and one more variable in front, which moves the others' slots.
		MethodNode platform = method("""
				static int run(int base) {
					String extra = String.valueOf(base);
					extra.length();
					int tripled = base * 3;
					int raised = base + 7;
					System.out.println(tripled);
					System.out.println(raised);
					return tripled - raised;
				}
				""");

		Alignment alignment = align(game, platform, false);

		assertEquals(List.of("0>0", "1>2", "2>3"), variables(game, platform, alignment));
		assertTrue(alignment.matched >= Recipe.code(game).size() - 1, "matched: " + alignment.matched);
		assertTrue(align(game, platform, true).matched < alignment.matched);
	}

	@Test
	void theVariableThePlatformAddsStandsForNoneOfTheGames() {
		MethodNode game = method("""
				static int run(int base) {
					int a = base * 3;
					System.out.println(a);
					System.out.println(a);
					return a;
				}
				""");
		MethodNode platform = method("""
				static int run(int base) {
					int tripled = base * 3;
					System.out.println(tripled);
					int other = 5;
					System.out.println(other);
					return tripled;
				}
				""");

		assertEquals(List.of("0>0", "1>1"), variables(game, platform, align(game, platform, false)));
	}

	@Test
	void namesThatCanBeTrustedDecide() {
		MethodNode game = method(GAME);
		MethodNode renamed = method(GAME.replace("int b =", "int c =").replace("println(b)", "println(c)").replace("a - b", "a - c"));

		// The platform's variable of another name is another variable.
		assertEquals(List.of("0>0", "1>1"), variables(game, renamed, align(game, renamed, true)));
		assertEquals(List.of("0>0", "1>1", "2>2"), variables(game, renamed, align(game, renamed, false)));
	}

	@Test
	void aMethodWithoutATableIsAlignedBySlots() {
		MethodNode game = method(GAME);
		MethodNode platform = method(GAME);
		platform.localVariables = null;

		Alignment alignment = align(game, platform, false);

		assertEquals(Recipe.code(game).size(), alignment.matched);
		assertTrue(Arrays.stream(alignment.original).allMatch(i -> i >= 0));
	}
}
