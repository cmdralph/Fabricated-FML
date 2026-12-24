package io.github.cmdralph.fabricatedfml.tools;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The getters that methods of a patched game ask where the game reads the field, which a platform has done at launch or
 * ahead of time. No patch touches such a method and it may name nothing the game lacks, but it is a change like the others:
 * a mod's subclass with its own such getter needs it.
 */
public final class FieldGetters {
	private FieldGetters() {
	}

	/** @return by method, as {@code class#name(args)ret}, the getters of its class it asks, as {@code name(args)ret} */
	public static Map<String, Set<String>> asked(Map<String, byte[]> vanilla, Map<String, byte[]> patched) {
		Map<String, Set<String>> asked = new TreeMap<>();
		vanilla.forEach((path, bytes) -> {
			byte[] after = patched.get(path);
			if (!path.endsWith(".class") || after == null || Arrays.equals(bytes, after)) return;
			Map<String, MethodNode> games = new HashMap<>();
			NestedClasses.node(bytes, ClassReader.SKIP_DEBUG).methods.forEach(method -> games.put(method.name + method.desc, method));
			ClassNode node = NestedClasses.node(after, ClassReader.SKIP_DEBUG);
			for (MethodNode method : node.methods) {
				MethodNode game = games.get(method.name + method.desc);
				Set<String> getters = game == null ? Set.of() : getters(node.name, game, method);
				if (!getters.isEmpty()) asked.put(node.name + "#" + method.name + method.desc, getters);
			}
		});
		return asked;
	}

	/** The getters of the class that are called more often than in the game, where a field of their type is read less often. */
	private static Set<String> getters(String owner, MethodNode game, MethodNode method) {
		Map<String, Integer> readBefore = reads(owner, game);
		Map<String, Integer> readAfter = reads(owner, method);
		Map<String, Integer> calledBefore = calls(owner, game);
		Set<String> getters = new TreeSet<>();
		calls(owner, method).forEach((call, times) -> {
			if (times <= calledBefore.getOrDefault(call, 0)) return;
			String type = call.substring(call.indexOf(')') + 1);
			boolean fewer = readBefore.entrySet().stream()
					.anyMatch(read -> read.getKey().endsWith(":" + type) && readAfter.getOrDefault(read.getKey(), 0) < read.getValue());
			if (fewer) getters.add(call);
		});
		return getters;
	}

	/** How often each of the class's own fields is read, by {@code name:desc}. */
	private static Map<String, Integer> reads(String owner, MethodNode method) {
		Map<String, Integer> reads = new HashMap<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD && field.owner.equals(owner)) {
				reads.merge(field.name + ":" + field.desc, 1, Integer::sum);
			}
		}
		return reads;
	}

	/** How often each of the class's own methods without arguments is called, by {@code name()ret}. */
	private static Map<String, Integer> calls(String owner, MethodNode method) {
		Map<String, Integer> calls = new HashMap<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL && call.owner.equals(owner)
					&& call.desc.startsWith("()")) {
				calls.merge(call.name + call.desc, 1, Integer::sum);
			}
		}
		return calls;
	}
}
