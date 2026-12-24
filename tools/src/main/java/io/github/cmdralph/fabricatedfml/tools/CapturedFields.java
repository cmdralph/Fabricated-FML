package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * The fields a compiler makes for what a class captures: the instance around it and the variables of the method it is in.
 * It names them after the source, so a platform built from decompiled code has other names than an obfuscated game. A hook on
 * the constructor would then fill the platform's fields, and the game's methods read theirs, which stay empty. Each is
 * given the name of the game's field that takes the same argument of the same constructor.
 */
final class CapturedFields {
	private CapturedFields() {
	}

	/** @param patched the platform's files, each class under the name of its vanilla counterpart */
	static Map<String, byte[]> align(Map<String, byte[]> vanilla, Map<String, byte[]> patched) {
		Map<String, String> renames = new TreeMap<>();
		patched.forEach((path, bytes) -> {
			byte[] game = vanilla.get(path);
			if (game == null || !path.endsWith(".class") || path.indexOf('$') < 0) return;
			ClassNode after = NestedClasses.node(bytes, ClassReader.SKIP_CODE);
			ClassNode before = NestedClasses.node(game, ClassReader.SKIP_CODE);
			Set<String> captured = missing(after, before);
			after.fields.stream().filter(field -> (field.access & Opcodes.ACC_SYNTHETIC) == 0).forEach(field -> captured.remove(key(field)));
			Set<String> unused = missing(before, after);
			if (captured.isEmpty() || unused.isEmpty()) return;
			pairs(NestedClasses.node(game, ClassReader.SKIP_FRAMES), NestedClasses.node(bytes, ClassReader.SKIP_FRAMES), captured, unused)
					.forEach((name, original) -> renames.put(after.name + "." + name, original));
		});
		return renames.isEmpty() ? patched : NestedClasses.rename(patched, renames);
	}

	/** The instance fields of the one that the other lacks, each as {@code name:desc}. */
	private static Set<String> missing(ClassNode node, ClassNode other) {
		Set<String> fields = new HashSet<>();
		for (FieldNode field : node.fields) {
			if ((field.access & Opcodes.ACC_STATIC) == 0) fields.add(key(field));
		}
		for (FieldNode field : other.fields) fields.remove(key(field));
		return fields;
	}

	private static String key(FieldNode field) {
		return field.name + ":" + field.desc;
	}

	/** By name of a captured field, the game's name of it. A field that two constructors disagree about is left out. */
	private static Map<String, String> pairs(ClassNode before, ClassNode after, Set<String> captured, Set<String> unused) {
		Map<String, Set<String>> found = new HashMap<>();
		for (MethodNode constructor : after.methods) {
			if (!constructor.name.equals("<init>")) continue;
			for (MethodNode game : before.methods) {
				if (!game.name.equals("<init>") || !game.desc.equals(constructor.desc)) continue;
				Map<Integer, String> games = filled(before.name, game, unused);
				filled(after.name, constructor, captured).forEach((argument, field) -> {
					String original = games.get(argument);
					if (original != null) found.computeIfAbsent(field, key -> new HashSet<>()).add(original);
				});
			}
		}
		Map<String, String> pairs = new TreeMap<>();
		List<String> taken = new ArrayList<>();
		found.values().forEach(taken::addAll);
		found.forEach((field, originals) -> {
			String original = originals.iterator().next();
			if (originals.size() == 1 && taken.indexOf(original) == taken.lastIndexOf(original)) pairs.put(name(field), name(original));
		});
		return pairs;
	}

	private static String name(String key) {
		return key.substring(0, key.indexOf(':'));
	}

	/** By argument, as the number of its variable, the field that a constructor puts it into as it is. */
	private static Map<Integer, String> filled(String owner, MethodNode constructor, Set<String> fields) {
		Map<Integer, String> filled = new HashMap<>();
		for (AbstractInsnNode insn : constructor.instructions) {
			if (insn.getOpcode() != Opcodes.PUTFIELD || !(value(insn.getPrevious()) instanceof VarInsnNode argument)) continue;
			FieldInsnNode put = (FieldInsnNode) insn;
			String field = put.name + ":" + put.desc;
			if (put.owner.equals(owner) && fields.contains(field) && argument.getOpcode() != Opcodes.RET) filled.put(argument.var, field);
		}
		return filled;
	}

	/** What loads a value, given the instruction before its use: newer compilers check the instance around for null between them. */
	private static AbstractInsnNode value(AbstractInsnNode last) {
		if (last == null || last.getOpcode() != Opcodes.POP || !(last.getPrevious() instanceof MethodInsnNode check)
				|| !check.name.equals("requireNonNull") || check.getPrevious().getOpcode() != Opcodes.DUP) {
			return last;
		}
		return check.getPrevious().getPrevious();
	}
}
