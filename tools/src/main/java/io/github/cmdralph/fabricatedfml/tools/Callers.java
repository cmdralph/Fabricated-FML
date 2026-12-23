package io.github.cmdralph.fabricatedfml.tools;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** Which of the game's methods make objects with one of its constructors. */
final class Callers {
	private Callers() {
	}

	/**
	 * The methods as {@code class#name(args)ret}; for a lambda that makes one, the methods that make the lambda.
	 *
	 * @param game  the game's files
	 * @param owner the constructor's class
	 */
	static Set<String> of(Map<String, byte[]> game, String owner, String desc) {
		References.Reference constructor = new References.Reference(owner, "<init>", desc);
		Set<String> callers = new TreeSet<>();
		game.forEach((path, bytes) -> {
			// A class that names it has its name in its constants, which is quicker to look for than to read the class.
			if (!path.endsWith(".class") || !new String(bytes, StandardCharsets.ISO_8859_1).contains(owner)) return;
			ClassNode node = NestedClasses.node(bytes, ClassReader.SKIP_DEBUG);
			for (MethodNode method : node.methods) {
				if (References.of(method).contains(constructor)) add(node, method, new TreeSet<>(), callers);
			}
		});
		return callers;
	}

	/** Adds the method, or in its place what makes it when it is the body of a lambda. */
	private static void add(ClassNode owner, MethodNode method, Set<String> seen, Set<String> callers) {
		String key = method.name + method.desc;
		if (!seen.add(key)) return;
		if ((method.access & Opcodes.ACC_SYNTHETIC) == 0) {
			callers.add(owner.name + "#" + key);
			return;
		}
		References.Reference body = new References.Reference(owner.name, method.name, method.desc);
		List<MethodNode> makers = owner.methods.stream().filter(other -> References.of(other).contains(body)).toList();
		makers.forEach(maker -> add(owner, maker, seen, callers));
	}
}
