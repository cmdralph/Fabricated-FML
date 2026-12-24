package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.AddedConstructors;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;

/**
 * Turns the constructors we write ourselves into ones of the game's classes. In Java they belong to a subclass and call
 * one of the game's constructors as {@code super(...)}; read as the game's class, that is {@code this(...)}. The subclass
 * goes, and its constructors join the file of the members its game class gets. An abstract method in it is for javac only,
 * where the game's class gets the same default method from two interfaces.
 */
final class WrittenConstructors {
	/** Ours are in the {@code written} package of a platform's. */
	private static final Pattern WRITTEN = Pattern.compile("io/github/cmdralph/fabricatedfml/[^/]+/written/.*\\.class");

	private WrittenConstructors() {
	}

	static void convert(Map<String, byte[]> ours) {
		for (String path : List.copyOf(ours.keySet())) {
			if (!WRITTEN.matcher(path).matches()) continue;
			ClassNode written = read(ours.remove(path));
			String target = written.superName;
			if (!written.fields.isEmpty()) throw new IllegalStateException(written.name + " has fields; only constructors are carried");
			Map<String, String> names = new HashMap<>(Map.of(written.name, target));
			written.methods.removeIf(method -> (method.access & Opcodes.ACC_ABSTRACT) != 0);
			for (MethodNode method : written.methods) {
				boolean lambda = (method.access & Opcodes.ACC_SYNTHETIC) != 0 && method.name.startsWith("lambda$");
				if (!lambda && !method.name.equals("<init>")) throw new IllegalStateException(written.name + "." + method.name + " is not a constructor");
				// The game's class has lambdas of its own, numbered the same way.
				if (lambda) names.put(written.name + "." + method.name + method.desc, "ffml$written$" + names.size());
			}
			ClassNode renamed = new ClassNode();
			written.accept(new ClassRemapper(renamed, new SimpleRemapper(Opcodes.ASM9, names)));

			String recipes = ClassRecipes.MEMBERS + target + ClassRecipes.SUFFIX;
			ClassNode into = new ClassNode();
			if (ours.containsKey(recipes)) into = read(ours.get(recipes));
			else into.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, target, null, "java/lang/Object", null);
			for (MethodNode method : renamed.methods) {
				if (into.methods.stream().anyMatch(other -> other.name.equals(method.name) && other.desc.equals(method.desc))) {
					throw new IllegalStateException(target + "." + method.name + method.desc + " is both generated and written in " + written.name);
				}
			}
			AddedConstructors.add(into, renamed);
			ClassWriter writer = new ClassWriter(0);
			into.accept(writer);
			ours.put(recipes, writer.toByteArray());
		}
	}

	private static ClassNode read(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.EXPAND_FRAMES);
		return node;
	}
}
