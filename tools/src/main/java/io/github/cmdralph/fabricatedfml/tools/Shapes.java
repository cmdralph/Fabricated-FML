package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;

/**
 * The superclasses the platform changes and the classes it unseals or makes concrete, as they go into the game's classes. A superclass goes
 * in when the game's constructors can call the new one's as they are. Where the new one takes other arguments, it goes in
 * only when the hooks can put the platform's constructors in the place of all of the game's.
 *
 * @param table        what is applied to the game's classes
 * @param constructors by class, the constructors of the game's that have to be the platform's for it, as
 *                     {@code <init>(args)V}
 * @param unfit        the classes whose new superclass can't go in
 */
public record Shapes(ClassShapes table, Map<String, List<String>> constructors, Set<String> unfit) {
	/**
	 * @param game     the game's files
	 * @param platform the patched game and the platform's classes
	 * @param kept     whether a method, as {@code class#name(args)ret}, stays the game's
	 */
	public static Shapes of(Map<String, byte[]> game, ClassBytesSource platform, Predicate<String> kept) {
		Map<String, String> superclasses = new TreeMap<>();
		Set<String> unsealed = new TreeSet<>();
		Set<String> concrete = new TreeSet<>();
		Map<String, List<String>> constructors = new LinkedHashMap<>();
		Set<String> unfit = new TreeSet<>();
		ClassBytesSource vanilla = Jars.classes(game);
		for (String path : new TreeSet<>(game.keySet())) {
			// The platform's extra anonymous classes shift the numbers of the game's: the same name isn't the same class.
			if (!path.endsWith(".class") || path.matches(".*\\$\\d+\\.class")) continue;
			String name = path.substring(0, path.length() - ".class".length());
			ClassNode before = vanilla.readNode(name, ClassReader.SKIP_DEBUG);
			ClassNode after = platform.readNode(name, ClassReader.SKIP_DEBUG);
			if (before == null || after == null || before.superName == null) continue;
			if (before.permittedSubclasses != null && after.permittedSubclasses == null) unsealed.add(name);
			if ((before.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) == Opcodes.ACC_ABSTRACT && (after.access & Opcodes.ACC_ABSTRACT) == 0) {
				concrete.add(name);
			}
			if (before.superName.equals(after.superName)) continue;
			ClassNode parent = platform.readNode(after.superName, ClassReader.SKIP_CODE);
			if (parent != null && fits(before, parent)) {
				superclasses.put(name, after.superName);
				continue;
			}
			List<String> replaced = parent == null || superCalls(before, after, parent) == null ? null : replaced(before, after, kept);
			if (replaced == null) {
				unfit.add(name);
			} else {
				superclasses.put(name, after.superName);
				constructors.put(name, replaced);
			}
		}
		return new Shapes(new ClassShapes(superclasses, unsealed, concrete, Map.of(), Map.of(), Map.of()), constructors, unfit);
	}

	/** Whether every constructor's call of the superclass's finds the same one in the new superclass. */
	private static boolean fits(ClassNode node, ClassNode parent) {
		for (MethodNode method : node.methods) {
			if (!method.name.equals("<init>")) continue;
			MethodInsnNode call = ClassShapes.superCall(method, node.superName);
			if (call != null && !has(parent, call.desc)) return false;
		}
		return true;
	}

	private static boolean has(ClassNode parent, String constructor) {
		return parent.methods.stream()
				.anyMatch(one -> one.name.equals("<init>") && one.desc.equals(constructor) && (one.access & Opcodes.ACC_PRIVATE) == 0);
	}

	/**
	 * For each constructor of the game's whose call the new superclass can't take, what it calls instead where the hook on it
	 * isn't there, as {@link ClassShapes#superCalls} says: the same constructor as the platform's of its parameters, in the end.
	 * Null where an argument of that can't be known without running the platform's code.
	 */
	public static Map<String, List<String>> superCalls(ClassNode before, ClassNode after, ClassNode parent) {
		Map<String, List<String>> calls = new TreeMap<>();
		for (MethodNode method : before.methods) {
			if (!method.name.equals("<init>")) continue;
			MethodInsnNode had = ClassShapes.superCall(method, before.superName);
			if (had == null || has(parent, had.desc)) continue;
			List<String> call = superCall(after, method.desc);
			if (call == null) return null;
			calls.put(method.name + method.desc, call);
		}
		return calls;
	}

	/** What a constructor of the platform's calls of its superclass's, through others of its own class. */
	private static List<String> superCall(ClassNode platform, String desc) {
		boolean handedOn = false;
		Set<String> seen = new TreeSet<>();
		String next = desc;
		while (seen.add(next)) {
			String wanted = next;
			MethodNode method = platform.methods.stream().filter(one -> one.name.equals("<init>") && one.desc.equals(wanted)).findFirst().orElse(null);
			if (method == null) return null;
			MethodInsnNode call = ClassShapes.superCall(method, platform.superName);
			if (call != null) return arguments(method, call, handedOn);
			MethodInsnNode other = FieldValues.handsOverTo(platform, method);
			if (other == null) return null;
			next = other.desc;
			handedOn = true;
		}
		return null;
	}

	/**
	 * The call's descriptor and arguments, where each is loaded by one instruction that says what it is.
	 *
	 * @param handedOn whether the constructor was reached through another, whose parameters are then not this one's
	 */
	private static List<String> arguments(MethodNode constructor, MethodInsnNode call, boolean handedOn) {
		Type[] types = Type.getArgumentTypes(call.desc);
		LinkedList<String> arguments = new LinkedList<>();
		AbstractInsnNode insn = previous(call);
		for (int i = types.length - 1; i >= 0; i--, insn = previous(insn)) {
			if (insn == null) return null;
			Integer number = number(insn);
			if (insn.getOpcode() == Opcodes.ACONST_NULL) {
				arguments.addFirst("null");
			} else if (number != null) {
				arguments.addFirst("=" + number);
			} else if (insn instanceof LdcInsnNode constant && constant.cst instanceof Type type && type.getSort() != Type.METHOD) {
				arguments.addFirst(type.getDescriptor());
			} else if (!handedOn && insn instanceof VarInsnNode load && load.getOpcode() == types[i].getOpcode(Opcodes.ILOAD) && load.var > 0
					&& load.var < Type.getArgumentsAndReturnSizes(constructor.desc) >> 2) {
				arguments.addFirst(String.valueOf(load.var));
			} else {
				return null;
			}
		}
		if (!(insn instanceof VarInsnNode self) || self.getOpcode() != Opcodes.ALOAD || self.var != 0) return null;
		arguments.addFirst(call.desc);
		return List.copyOf(arguments);
	}

	/** The {@code int} or smaller that an instruction loads as written, or null. */
	private static Integer number(AbstractInsnNode insn) {
		int opcode = insn.getOpcode();
		if (opcode >= Opcodes.ICONST_M1 && opcode <= Opcodes.ICONST_5) return opcode - Opcodes.ICONST_0;
		if (insn instanceof IntInsnNode push && opcode != Opcodes.NEWARRAY) return push.operand;
		return insn instanceof LdcInsnNode constant && constant.cst instanceof Integer value ? value : null;
	}

	private static AbstractInsnNode previous(AbstractInsnNode insn) {
		if (insn == null) return null;
		AbstractInsnNode previous = insn.getPrevious();
		while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
		return previous;
	}

	/**
	 * The constructors of the game's that call a superclass's, in the game or on the platform, each of which the platform's
	 * of the same parameters takes the place of; null when one can't be replaced, as the class then keeps its superclass.
	 */
	private static List<String> replaced(ClassNode before, ClassNode after, Predicate<String> kept) {
		List<String> replaced = new ArrayList<>();
		for (MethodNode method : before.methods) {
			if (!method.name.equals("<init>")) continue;
			MethodNode theirs = after.methods.stream().filter(one -> one.name.equals("<init>") && one.desc.equals(method.desc)).findFirst()
					.orElse(null);
			if (theirs == null) return null;
			MethodInsnNode handed = FieldValues.handsOverTo(before, method);
			MethodInsnNode hands = FieldValues.handsOverTo(after, theirs);
			// Both hand over to the same one of the game's, which is looked at itself.
			if (handed != null && hands != null && handed.desc.equals(hands.desc)) continue;
			String key = "<init>" + method.desc;
			if (kept.test(before.name + "#" + key)) return null;
			replaced.add(key);
		}
		return replaced;
	}
}
