package io.github.cmdralph.fabricatedfml.tools.patches;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.Platform;

/**
 * Everything the generator reads.
 *
 * @param vanilla  the game before any change
 * @param neoforge the platform jar's files
 * @param shapes   the superclasses the platform changes and the classes it unseals, which happens after the recipes are cooked
 */
record Games(Platform platform, ClassIndex vanilla, Map<String, byte[]> neoforge, MemberList members, HookRules rules,
		ClassShapes shapes) {
	static Games of(Platform platform, Map<String, byte[]> neoforge, MemberList members, HookRules rules) throws IOException {
		return new Games(platform, new ClassIndex(Jars.classes(platform.vanilla)), neoforge, members, rules, shapes(platform, neoforge));
	}

	/** As the runtime tables have them: a class gets a new superclass when all its constructors can call that one's. */
	private static ClassShapes shapes(Platform platform, Map<String, byte[]> neoforge) {
		ClassBytesSource patched = Jars.classes(platform.patched).or(Jars.classes(neoforge));
		Map<String, String> superclasses = new LinkedHashMap<>();
		Set<String> unsealed = new TreeSet<>();
		platform.vanilla.forEach((path, bytes) -> {
			// The platform's extra anonymous classes shift the numbers of the game's.
			if (!path.endsWith(".class") || path.matches(".*\\$\\d+\\.class")) return;
			String name = path.substring(0, path.length() - ".class".length());
			ClassNode after = patched.readNode(name, ClassReader.SKIP_CODE);
			if (after == null) return;
			ClassNode before = node(bytes, ClassReader.SKIP_DEBUG);
			if (before.superName == null) return;
			if (before.permittedSubclasses != null && after.permittedSubclasses == null) unsealed.add(name);
			if (!before.superName.equals(after.superName) && fits(before, patched.readNode(after.superName, ClassReader.SKIP_CODE))) {
				superclasses.put(name, after.superName);
			}
		});
		return new ClassShapes(superclasses, unsealed, Map.of(), Map.of());
	}

	private static boolean fits(ClassNode node, ClassNode parent) {
		if (parent == null) return false;
		for (MethodNode method : node.methods) {
			if (!method.name.equals("<init>")) continue;
			MethodInsnNode call = ClassShapes.superCall(method, node.superName);
			if (call != null && parent.methods.stream()
					.noneMatch(one -> one.name.equals("<init>") && one.desc.equals(call.desc) && (one.access & Opcodes.ACC_PRIVATE) == 0)) {
				return false;
			}
		}
		return true;
	}

	static ClassNode node(byte[] bytes, int parsingOptions) {
		ClassNode node = new ClassNode();
		new ClassReader(bytes).accept(node, parsingOptions);
		return node;
	}
}
