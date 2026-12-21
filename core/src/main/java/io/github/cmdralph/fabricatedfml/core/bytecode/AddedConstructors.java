package io.github.cmdralph.fabricatedfml.core.bytecode;

import java.util.HashSet;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Constructors the platform adds to a game class, which no mixin can. A class file of their own carries them, with the
 * lambdas they use; their code already names the game's class.
 */
public final class AddedConstructors {
	private static final String FOLDER = "io/github/cmdralph/fabricatedfml/neoforge/constructors/";

	private AddedConstructors() {
	}

	/** The internal name of the class that carries a game class's constructors. */
	public static String carrier(String target) {
		return FOLDER + target.replace('/', '_').replace('$', '_');
	}

	/**
	 * Puts the carrier's methods after the class's own, so that whoever looks for the first constructor still finds the
	 * game's. What the class already has stays as it is.
	 */
	public static void add(ClassNode target, ClassNode carrier) {
		Set<String> present = new HashSet<>();
		target.methods.forEach(method -> present.add(method.name + method.desc));
		for (MethodNode method : carrier.methods) {
			if (present.add(method.name + method.desc)) target.methods.add(method);
		}
	}
}
