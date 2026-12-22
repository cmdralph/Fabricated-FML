package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Finds the instructions that compute the value an instruction stores in a field. */
final class Expression {
	/** Stands for an instruction whose effect isn't followed. */
	private static final int[] UNKNOWN = null;

	private Expression() {
	}

	/**
	 * The instructions between the object and the store, or null when they aren't all in one piece.
	 *
	 * @param parameters whether the value may use the constructor's parameters and what the object holds by then
	 */
	static List<AbstractInsnNode> of(ClassNode owner, MethodNode method, FieldInsnNode put, boolean parameters) {
		boolean onObject = put.getOpcode() == Opcodes.PUTFIELD;
		int needed = Type.getType(put.desc).getSize() + (onObject ? 1 : 0);
		List<AbstractInsnNode> found = new ArrayList<>();
		AbstractInsnNode insn = put;
		while (needed > 0) {
			insn = before(insn);
			int[] effect = insn == null ? UNKNOWN : effect(insn);
			if (effect == UNKNOWN || effect[1] > needed || !allowed(owner, method, insn, parameters)) return null;
			needed += effect[0] - effect[1];
			found.add(insn);
		}
		Collections.reverse(found);
		if (!onObject) return found;
		return isThis(found.get(0)) ? found.subList(1, found.size()) : null;
	}

	/** The previous instruction; labels and line numbers have no opcode. */
	static AbstractInsnNode before(AbstractInsnNode insn) {
		AbstractInsnNode previous = insn.getPrevious();
		while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
		return previous;
	}

	/** Whether an instruction loads the object a method is called on. */
	static boolean isThis(AbstractInsnNode insn) {
		return insn instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD && load.var == 0;
	}

	private static boolean allowed(ClassNode owner, MethodNode method, AbstractInsnNode insn, boolean parameters) {
		if (insn instanceof VarInsnNode load) {
			if (!parameters) return isThis(load);
			int slots = Type.getArgumentsAndReturnSizes(method.desc) >> 2;
			return load.var < slots && !changes(method, load.var);
		}
		if (parameters) return true;
		// Before the constructor's own code has run, the object may be passed on but not asked for anything.
		if (insn instanceof FieldInsnNode read) return read.getOpcode() == Opcodes.GETSTATIC || !read.owner.equals(owner.name);
		return !(insn instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC || call.name.equals("<init>")
				|| !call.owner.equals(owner.name);
	}

	private static boolean changes(MethodNode method, int slot) {
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof VarInsnNode store && store.getOpcode() >= Opcodes.ISTORE && store.getOpcode() <= Opcodes.ASTORE && store.var == slot
					|| insn instanceof IincInsnNode add && add.var == slot) {
				return true;
			}
		}
		return false;
	}

	/** The stack slots an instruction takes and gives. */
	private static int[] effect(AbstractInsnNode insn) {
		int opcode = insn.getOpcode();
		if (insn instanceof MethodInsnNode call) return call(call.desc, opcode == Opcodes.INVOKESTATIC ? 0 : 1);
		if (insn instanceof InvokeDynamicInsnNode dynamic) return call(dynamic.desc, 0);
		if (insn instanceof FieldInsnNode field) {
			int size = Type.getType(field.desc).getSize();
			return opcode == Opcodes.GETSTATIC ? effect(0, size) : opcode == Opcodes.GETFIELD ? effect(1, size) : UNKNOWN;
		}
		return switch (opcode) {
			case Opcodes.LDC -> effect(0, insn instanceof LdcInsnNode ldc && (ldc.cst instanceof Long || ldc.cst instanceof Double) ? 2 : 1);
			case Opcodes.LCONST_0, Opcodes.LCONST_1, Opcodes.DCONST_0, Opcodes.DCONST_1, Opcodes.LLOAD, Opcodes.DLOAD -> effect(0, 2);
			case Opcodes.ACONST_NULL, Opcodes.ICONST_M1, Opcodes.ICONST_0, Opcodes.ICONST_1, Opcodes.ICONST_2, Opcodes.ICONST_3, Opcodes.ICONST_4,
					Opcodes.ICONST_5, Opcodes.FCONST_0, Opcodes.FCONST_1, Opcodes.FCONST_2, Opcodes.BIPUSH, Opcodes.SIPUSH, Opcodes.ILOAD,
					Opcodes.FLOAD, Opcodes.ALOAD, Opcodes.NEW -> effect(0, 1);
			case Opcodes.CHECKCAST, Opcodes.INSTANCEOF, Opcodes.NEWARRAY, Opcodes.ANEWARRAY, Opcodes.ARRAYLENGTH, Opcodes.INEG, Opcodes.I2F,
					Opcodes.F2I -> effect(1, 1);
			case Opcodes.DUP -> effect(1, 2);
			case Opcodes.IADD, Opcodes.ISUB, Opcodes.IMUL, Opcodes.IDIV, Opcodes.FADD, Opcodes.FSUB, Opcodes.FMUL, Opcodes.FDIV, Opcodes.IAND,
					Opcodes.IOR, Opcodes.IXOR, Opcodes.AALOAD, Opcodes.IALOAD -> effect(2, 1);
			case Opcodes.AASTORE, Opcodes.IASTORE, Opcodes.FASTORE, Opcodes.BASTORE, Opcodes.CASTORE, Opcodes.SASTORE -> effect(3, 0);
			case Opcodes.LASTORE, Opcodes.DASTORE -> effect(4, 0);
			default -> UNKNOWN;
		};
	}

	private static int[] call(String desc, int object) {
		int sizes = Type.getArgumentsAndReturnSizes(desc);
		// The arguments' size counts the object in any case.
		return effect((sizes >> 2) - 1 + object, sizes & 3);
	}

	private static int[] effect(int takes, int gives) {
		return new int[] {takes, gives};
	}
}
