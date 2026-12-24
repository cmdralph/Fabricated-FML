package io.github.cmdralph.fabricatedfml.tools;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The methods that ask a getter of their class where the game reads the field, which a platform has done at launch or ahead
 * of time. No patch touches them and they may name nothing the game lacks, but they are changes like the others.
 */
final class FieldGetters {
	private FieldGetters() {
	}

	/** @return the methods, as {@code class#name(args)ret} */
	static Set<String> asked(Map<String, byte[]> vanilla, Map<String, byte[]> patched) {
		Set<String> asked = new TreeSet<>();
		vanilla.forEach((path, bytes) -> {
			byte[] after = patched.get(path);
			if (!path.endsWith(".class") || after == null || Arrays.equals(bytes, after)) return;
			Map<String, MethodNode> games = new HashMap<>();
			NestedClasses.node(bytes, ClassReader.SKIP_DEBUG).methods.forEach(method -> games.put(method.name + method.desc, method));
			ClassNode node = NestedClasses.node(after, ClassReader.SKIP_DEBUG);
			for (MethodNode method : node.methods) {
				MethodNode game = games.get(method.name + method.desc);
				if (game != null && asks(node.name, game, method)) asked.add(node.name + "#" + method.name + method.desc);
			}
		});
		return asked;
	}

	/** Whether a field of the class is read less often than in the game, and a getter of its type called more often. */
	private static boolean asks(String owner, MethodNode game, MethodNode method) {
		Map<String, Integer> before = uses(owner, game);
		Map<String, Integer> after = uses(owner, method);
		return before.entrySet().stream().anyMatch(read -> {
			if (!read.getKey().startsWith(":") || after.getOrDefault(read.getKey(), 0) >= read.getValue()) return false;
			String getter = "()" + read.getKey().substring(1, read.getKey().indexOf(' '));
			return after.entrySet().stream()
					.anyMatch(call -> call.getKey().endsWith(getter) && call.getValue() > before.getOrDefault(call.getKey(), 0));
		});
	}

	/** How often the class's own fields are read, by {@code :type} and name, and its methods are called. */
	private static Map<String, Integer> uses(String owner, MethodNode method) {
		Map<String, Integer> uses = new HashMap<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD && field.owner.equals(owner)) {
				uses.merge(":" + field.desc + " " + field.name, 1, Integer::sum);
			} else if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL && call.owner.equals(owner)) {
				uses.merge(call.name + call.desc, 1, Integer::sum);
			}
		}
		return uses;
	}
}
