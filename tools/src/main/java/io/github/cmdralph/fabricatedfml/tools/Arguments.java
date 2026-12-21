package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;

/**
 * The instructions that compute one argument of a {@code this(...)} call, when they can be run anywhere: they read no
 * parameter or variable and make no lambda. Only straight code is read.
 */
final class Arguments {
	/** A value on the stack: where its computation starts, and whether it can be computed elsewhere. */
	private static final class Value {
		private final int start;
		private boolean bound;

		private Value(int start, boolean bound) {
			this.start = start;
			this.bound = bound;
		}
	}

	private final List<Value> stack = new ArrayList<>();

	private Arguments() {
	}

	/** @return the instructions of the argument at {@code index}, or null when they can't be told or need a parameter */
	static List<AbstractInsnNode> of(MethodNode constructor, MethodInsnNode call, int index) {
		List<AbstractInsnNode> code = new ArrayList<>();
		for (AbstractInsnNode insn : constructor.instructions) {
			if (insn instanceof JumpInsnNode || insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode) return null;
			if (insn.getOpcode() >= 0) code.add(insn);
		}
		Arguments arguments = new Arguments();
		int at = 0;
		while (code.get(at) != call) {
			if (!arguments.step(code.get(at), at)) return null;
			at++;
		}
		// The stack holds this, then the arguments.
		Value value = arguments.stack.get(index + 1);
		int end = index + 2 < arguments.stack.size() ? arguments.stack.get(index + 2).start : at;
		return value.bound ? null : List.copyOf(code.subList(value.start, end));
	}

	/** Runs one instruction on the stack; false for one this doesn't follow. */
	private boolean step(AbstractInsnNode insn, int at) {
		int opcode = insn.getOpcode();
		if (opcode >= Opcodes.ACONST_NULL && opcode <= Opcodes.LDC || opcode == Opcodes.GETSTATIC || opcode == Opcodes.NEW) {
			stack.add(new Value(at, false));
		} else if (opcode >= Opcodes.ILOAD && opcode <= Opcodes.ALOAD) {
			stack.add(new Value(at, true));
		} else if (opcode == Opcodes.DUP) {
			stack.add(stack.get(stack.size() - 1));
		} else if (opcode >= Opcodes.IALOAD && opcode <= Opcodes.SALOAD) {
			combine(2, at);
		} else if (opcode >= Opcodes.IASTORE && opcode <= Opcodes.SASTORE) {
			Value stored = take(2, at);
			stack.get(stack.size() - 1).bound |= stored.bound;
		} else if (opcode >= Opcodes.INEG && opcode <= Opcodes.DNEG || opcode >= Opcodes.I2L && opcode <= Opcodes.I2S
				|| opcode == Opcodes.GETFIELD || opcode == Opcodes.NEWARRAY || opcode == Opcodes.ANEWARRAY || opcode == Opcodes.ARRAYLENGTH
				|| opcode == Opcodes.CHECKCAST || opcode == Opcodes.INSTANCEOF) {
			combine(1, at);
		} else if (opcode >= Opcodes.IADD && opcode <= Opcodes.LXOR || opcode >= Opcodes.LCMP && opcode <= Opcodes.DCMPG) {
			combine(2, at);
		} else if (insn instanceof MethodInsnNode call) {
			invoke(call, at);
		} else {
			return false;
		}
		return true;
	}

	private void invoke(MethodInsnNode call, int at) {
		int count = Type.getArgumentTypes(call.desc).length + (call.getOpcode() == Opcodes.INVOKESTATIC ? 0 : 1);
		if (call.name.equals("<init>")) {
			// The object made stays on the stack under the copy the constructor takes.
			Value taken = take(count, at);
			stack.get(stack.size() - 1).bound |= taken.bound;
		} else if (Type.getReturnType(call.desc) == Type.VOID_TYPE) {
			take(count, at);
		} else {
			combine(count, at);
		}
	}

	/** Takes values off the stack and returns them as one. */
	private Value take(int count, int at) {
		int start = at;
		boolean bound = false;
		for (int i = 0; i < count; i++) {
			Value value = stack.remove(stack.size() - 1);
			start = value.start;
			bound |= value.bound;
		}
		return new Value(start, bound);
	}

	private void combine(int count, int at) {
		stack.add(take(count, at));
	}
}
