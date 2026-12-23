package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.enums.EnumInfo;
import io.github.cmdralph.fabricatedfml.core.enums.EnumPatch;

/**
 * Reads from a patched enum what the runtime has to do to the game's, so that it takes added constants. Only what is
 * written in one of the shapes known here is taken over; where the patch does more, the enum is listed as lacking it,
 * and mods that would add to it aren't loaded.
 *
 * @param game    the enum as the game has it, with its code
 * @param patched as the platform's patched game has it, with its code
 */
record EnumPatches(ClassNode game, ClassNode patched) {
	/**
	 * @param declared what the patched class says of itself
	 * @param present  the descriptors of the constructors that are there at runtime
	 * @param fields   the names of the fields that are there at runtime
	 * @param types    whether a class is there at runtime
	 */
	EnumPatch read(EnumInfo declared, Set<String> present, Set<String> fields, Predicate<String> types) {
		boolean pathNames = keepsNamesAsPaths(declared);
		if ((game.access & Opcodes.ACC_ABSTRACT) == 0) {
			return pathNames ? new EnumPatch(List.of(), Map.of(), Map.of(), true, null) : EnumPatch.NONE;
		}
		if ((patched.access & Opcodes.ACC_ABSTRACT) != 0) return EnumPatch.lacking("it is abstract");

		Map<String, List<String>> constructors = new TreeMap<>();
		Map<String, String> added = new TreeMap<>();
		for (String descriptor : declared.constructors()) {
			List<String> kept = present.contains(descriptor) ? null : kept(constructor(patched, descriptor));
			if (kept == null) continue;
			constructors.put(descriptor, kept);
			Type[] arguments = Type.getArgumentTypes(descriptor);
			for (int i = 0; i < kept.size(); i++) {
				if (!fields.contains(kept.get(i))) added.put(kept.get(i), arguments[i + 2].getDescriptor());
			}
		}
		List<EnumPatch.Delegate> methods = new ArrayList<>();
		for (MethodNode method : game.methods) {
			if ((method.access & Opcodes.ACC_ABSTRACT) == 0) continue;
			EnumPatch.Delegate delegate = delegate(method);
			if (delegate == null || !types.test(delegate.type())) return lacking("the body of " + method.name);
			if (!fields.contains(delegate.field())) added.put(delegate.field(), "L" + delegate.type() + ";");
			methods.add(delegate);
		}
		if (methods.isEmpty()) return lacking("the methods that its constants implement");
		return new EnumPatch(methods, added, constructors, pathNames, null);
	}

	private static EnumPatch lacking(String what) {
		return EnumPatch.lacking("it is abstract, and Fabricated-FML can't give it " + what + " that NeoForge's patch does");
	}

	/** The method as the patched class has it, where it only passes the call on to a field of its own; else null. */
	private EnumPatch.Delegate delegate(MethodNode abstracted) {
		MethodNode method = method(patched, abstracted.name, abstracted.desc);
		List<AbstractInsnNode> code = code(method);
		Type[] arguments = Type.getArgumentTypes(abstracted.desc);
		if (code.size() != arguments.length + 4 || !isLoad(code.get(0), Opcodes.ALOAD, 0)) return null;
		if (!(code.get(1) instanceof FieldInsnNode field) || field.getOpcode() != Opcodes.GETFIELD || !field.owner.equals(patched.name)
				|| !field.desc.startsWith("L")) return null;
		int slot = 1;
		for (int i = 0; i < arguments.length; i++) {
			if (!isLoad(code.get(i + 2), arguments[i].getOpcode(Opcodes.ILOAD), slot)) return null;
			slot += arguments[i].getSize();
		}
		String type = Type.getType(field.desc).getInternalName();
		if (!(code.get(arguments.length + 2) instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKEINTERFACE || !call.owner.equals(type)
				|| !call.desc.equals(abstracted.desc)) return null;
		if (code.get(arguments.length + 3).getOpcode() != Type.getReturnType(abstracted.desc).getOpcode(Opcodes.IRETURN)) return null;
		return new EnumPatch.Delegate(abstracted.name, abstracted.desc, field.name, type, call.name);
	}

	/**
	 * The fields that a constructor keeps its parameters in, after the name and ordinal, where it does nothing else; else
	 * null.
	 */
	private List<String> kept(MethodNode constructor) {
		if (constructor == null) return null;
		List<AbstractInsnNode> code = code(constructor);
		Type[] arguments = Type.getArgumentTypes(constructor.desc);
		int own = arguments.length - 2;
		if (code.size() != 3 * own + 5 || !isLoad(code.get(0), Opcodes.ALOAD, 0) || !isLoad(code.get(1), Opcodes.ALOAD, 1)
				|| !isLoad(code.get(2), Opcodes.ILOAD, 2) || !(code.get(3) instanceof MethodInsnNode call) || !call.owner.equals("java/lang/Enum")
				|| code.get(code.size() - 1).getOpcode() != Opcodes.RETURN) return null;
		String[] kept = new String[own];
		for (int i = 4; i < code.size() - 1; i += 3) {
			if (!isLoad(code.get(i), Opcodes.ALOAD, 0) || !(code.get(i + 1) instanceof VarInsnNode load)
					|| !(code.get(i + 2) instanceof FieldInsnNode field) || field.getOpcode() != Opcodes.PUTFIELD || !field.owner.equals(patched.name)) return null;
			int parameter = parameter(arguments, load.var);
			if (parameter < 2 || kept[parameter - 2] != null || !field.desc.equals(arguments[parameter].getDescriptor())
					|| load.getOpcode() != arguments[parameter].getOpcode(Opcodes.ILOAD)) return null;
			kept[parameter - 2] = field.name;
		}
		return Arrays.asList(kept);
	}

	/** Which parameter of a constructor is in the local variable, or -1. */
	private static int parameter(Type[] arguments, int slot) {
		int at = 1;
		for (int i = 0; i < arguments.length; i++) {
			if (at == slot) return i;
			at += arguments[i].getSize();
		}
		return -1;
	}

	/**
	 * Whether the platform's constructors, unlike the game's, keep the name they are given with {@code /} for {@code :}, as
	 * one that goes into a file's path has to.
	 */
	private boolean keepsNamesAsPaths(EnumInfo declared) {
		int named = declared.named();
		if (named < 0 || declared.constructors().isEmpty()) return false;
		for (String descriptor : declared.constructors()) {
			Type[] arguments = Type.getArgumentTypes(descriptor);
			if (named + 2 >= arguments.length) return false;
			int slot = 1;
			for (int i = 0; i < named + 2; i++) slot += arguments[i].getSize();
			if (!replacesColons(constructor(patched, descriptor), slot) || replacesColons(constructor(game, descriptor), slot)) return false;
		}
		return true;
	}

	private static boolean replacesColons(MethodNode constructor, int slot) {
		List<AbstractInsnNode> code = code(constructor);
		for (int i = 0; i + 3 < code.size(); i++) {
			if (isLoad(code.get(i), Opcodes.ALOAD, slot) && code.get(i + 1) instanceof LdcInsnNode colon && ":".equals(colon.cst)
					&& code.get(i + 2) instanceof LdcInsnNode slash && "/".equals(slash.cst) && code.get(i + 3) instanceof MethodInsnNode call
					&& call.owner.equals("java/lang/String") && (call.name.equals("replaceAll") || call.name.equals("replace"))) return true;
		}
		return false;
	}

	private static boolean isLoad(AbstractInsnNode instruction, int opcode, int slot) {
		return instruction instanceof VarInsnNode load && load.getOpcode() == opcode && load.var == slot;
	}

	private static MethodNode method(ClassNode node, String name, String descriptor) {
		return node.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(descriptor)).findFirst().orElse(null);
	}

	private static MethodNode constructor(ClassNode node, String descriptor) {
		return method(node, "<init>", descriptor);
	}

	/** The instructions of a method, without labels and line numbers; none when there is no method. */
	private static List<AbstractInsnNode> code(MethodNode method) {
		return method == null ? List.of() : Arrays.stream(method.instructions.toArray()).filter(instruction -> instruction.getOpcode() >= 0).toList();
	}
}
