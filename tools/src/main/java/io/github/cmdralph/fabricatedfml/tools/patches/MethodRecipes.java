package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.List;
import java.util.function.Function;

import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.AnalyzerException;

import io.github.cmdralph.fabricatedfml.tools.CanonicalCode;

/**
 * The door to the recipes for what else changes one of the game's methods: the added members, whose first values go into
 * the game's constructors.
 */
public final class MethodRecipes {
	private MethodRecipes() {
	}

	/**
	 * Which of the game's instructions each of the platform's is, or -1; both count real instructions only.
	 *
	 * @param game     the game's method
	 * @param platform the platform's method of the same name
	 * @param named    whether both call their local variables the same
	 */
	public static int[] align(ClassNode gameClass, MethodNode game, ClassNode platformClass, MethodNode platform, boolean named) {
		return Alignment.of(game, lambdas(gameClass), platform, lambdas(platformClass), named).original;
	}

	/**
	 * Writes a method of a class as a recipe over the game's method of the same name, and proves that the recipe makes it.
	 *
	 * @param owner  the class, by internal name
	 * @param game   the game's method, with expanded frames
	 * @param method the method as it is to be, with expanded frames; it names what the class will hold
	 */
	public static MethodNode write(String owner, MethodNode game, MethodNode method) throws AnalyzerException {
		// The method is the game's with code put in, so its variables are called the same.
		Alignment alignment = Alignment.of(game, Handle::toString, method, Handle::toString, true);
		Matching matching = Matching.of(List.of(game), alignment, method, Handle::toString, Handle::toString, insn -> false, Integer.MAX_VALUE, true);
		return new RecipeWriter(owner, game, List.of(game), method, matching, handle -> handle, (to, name, desc) -> null).write().recipe();
	}

	/** A lambda reads as its descriptor: the two builds number them differently. */
	private static Function<Handle, String> lambdas(ClassNode owner) {
		return handle -> CanonicalCode.lambda(owner, handle) == null ? handle.toString() : "lambda" + handle.getDesc();
	}
}
