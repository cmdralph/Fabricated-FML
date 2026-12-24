package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * The constants the platform adds to an enum of the game's. The enum can have them where they come after all of the game's,
 * which then keep their numbers: each is made in the static initialiser as any field's value is, and the method that lists
 * the constants, which the compiler makes for {@code values()}, becomes the platform's.
 */
final class EnumConstants {
	private EnumConstants() {
	}

	/** Why the enum can't have the platform's constants, all of them or none, or null when it can. */
	static String obstacle(ClassNode game, ClassNode patched) {
		MethodNode before = list(game);
		MethodNode after = list(patched);
		if (before == null || after == null || !before.name.equals(after.name)) return "no method lists the constants";
		List<String> own = listed(before);
		List<String> all = listed(after);
		if (all.size() < own.size() || !all.subList(0, own.size()).equals(own)) return "the game's constants would get other numbers";
		for (String added : all.subList(own.size(), all.size())) {
			if (!isPlain(patched, added)) return added + " has a body, and nothing may extend the game's enum";
		}
		return null;
	}

	/** The method that puts all constants in an array, or null. */
	static MethodNode list(ClassNode node) {
		String desc = "()[L" + node.name + ";";
		int access = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC;
		return node.methods.stream().filter(method -> method.desc.equals(desc) && (method.access & access) == access).findFirst().orElse(null);
	}

	private static List<String> listed(MethodNode list) {
		List<String> constants = new ArrayList<>();
		for (AbstractInsnNode insn : list.instructions) {
			if (insn.getOpcode() == Opcodes.GETSTATIC) constants.add(((FieldInsnNode) insn).name);
		}
		return constants;
	}

	/** Whether the constant is made as an object of the enum itself. */
	private static boolean isPlain(ClassNode node, String constant) {
		for (MethodNode method : node.methods) {
			if (!method.name.equals("<clinit>")) continue;
			String made = null;
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof TypeInsnNode type && insn.getOpcode() == Opcodes.NEW && isOf(node, type.desc)) made = type.desc;
				if (insn instanceof FieldInsnNode put && insn.getOpcode() == Opcodes.PUTSTATIC && put.name.equals(constant)) return node.name.equals(made);
			}
		}
		return false;
	}

	private static boolean isOf(ClassNode node, String type) {
		return type.equals(node.name) || type.startsWith(node.name + "$");
	}

	static boolean is(FieldNode field) {
		return (field.access & Opcodes.ACC_ENUM) != 0;
	}
}
