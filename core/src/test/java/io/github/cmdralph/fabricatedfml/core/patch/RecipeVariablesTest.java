package io.github.cmdralph.fabricatedfml.core.patch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** The game's variables over code that a recipe copies in pieces, between variables of the platform's in the same slot. */
class RecipeVariablesTest {
	private static final String RUN = "run()V";

	/** Java refuses a class with two variables of one name over the same code. */
	@Test
	void twoLoopsWhosePiecesAreMixedNameTheirVariableOnce() {
		// An own variable of the platform's, between pieces of both loops.
		MethodNode recipe = recipe(List.of(copy(0, 3), copy(7, 8), List.of(), copy(3, 4), copy(8, 9), List.of(), copy(4, 5), copy(9, 11)));

		assertEquals(List.of("j 4..6", "j 8..10", "i 2..4", "i 6..8", "i 10..11", "i 3..4", "i 10..12"), cooked(recipe));
	}

	@Test
	void aVariableIsNotThereWhereNoneOfItsCodeIs() {
		MethodNode recipe = recipe(List.of(copy(0, 3), List.of(), copy(5, 6), List.of(), copy(3, 5), copy(10, 11)));

		assertEquals(List.of("j 3..5", "j 6..8", "i 2..3", "i 8..10"), cooked(recipe));
	}

	@Test
	void aCopyPutsVariablesWhereTheRecipeSays() {
		MethodNode recipe = new MethodNode(Opcodes.ACC_STATIC, "other", "()V", null, null);
		recipe.instructions.add(Recipe.copy(RUN, 0, 5, Map.of(0, 4)));
		recipe.instructions.add(Recipe.copy(RUN, 5, 11, Map.of(0, 0, 3, 7)));
		MethodNode made = new MethodNode(Opcodes.ACC_STATIC, "other", "()V", null, null);
		MethodNode game = game();
		Recipe.cook(recipe, made, key -> key.equals(RUN) ? game : null);

		assertEquals("4 4 4 4 0 0 0 0", slots(made));
		assertEquals("0 0 0 0 0 0 0 0", slots(game));
	}

	private static String slots(MethodNode method) {
		return Recipe.code(method).stream().filter(insn -> insn instanceof VarInsnNode || insn instanceof IincInsnNode)
				.map(insn -> String.valueOf(insn instanceof VarInsnNode store ? store.var : ((IincInsnNode) insn).var)).collect(Collectors.joining(" "));
	}

	/** Two loops, each with a variable {@code i} that three instructions count up. */
	private static MethodNode game() {
		MethodNode game = new MethodNode(Opcodes.ACC_STATIC, "run", "()V", null, null);
		for (int loop = 0; loop < 2; loop++) {
			game.visitInsn(Opcodes.ICONST_0);
			game.visitVarInsn(Opcodes.ISTORE, 0);
			Label start = new Label();
			game.visitLabel(start);
			for (int i = 1; i < 4; i++) game.visitIincInsn(0, i);
			Label end = new Label();
			game.visitLabel(end);
			game.visitLocalVariable("i", "I", null, start, end, 0);
		}
		game.visitInsn(Opcodes.RETURN);
		return game;
	}

	private static List<Integer> copy(int from, int to) {
		return List.of(from, to);
	}

	/** Copies of the game's code; an empty piece is two instructions of the platform's own, under a variable of its own. */
	private static MethodNode recipe(List<List<Integer>> pieces) {
		MethodNode recipe = new MethodNode(Opcodes.ACC_STATIC, "run", "()V", null, null);
		for (List<Integer> piece : pieces) {
			if (!piece.isEmpty()) {
				recipe.instructions.add(Recipe.copy(RUN, piece.get(0), piece.get(1)));
				continue;
			}
			Label start = new Label();
			Label end = new Label();
			recipe.visitLabel(start);
			recipe.visitInsn(Opcodes.NOP);
			recipe.visitIincInsn(0, 9);
			recipe.visitLabel(end);
			recipe.visitLocalVariable("j", "I", null, start, end, 0);
		}
		return recipe;
	}

	/** What the table of the made method says, each variable with the instructions it is there for. */
	private static List<String> cooked(MethodNode recipe) {
		MethodNode game = game();
		Recipe.cook(recipe, game, key -> key.equals(RUN) ? game : null);
		return game.localVariables.stream().map(one -> one.name + " " + at(game, one.start) + ".." + at(game, one.end)).toList();
	}

	private static int at(MethodNode method, LabelNode label) {
		AbstractInsnNode[] code = method.instructions.toArray();
		return (int) IntStream.range(0, method.instructions.indexOf(label)).filter(i -> code[i].getOpcode() >= 0).count();
	}
}
