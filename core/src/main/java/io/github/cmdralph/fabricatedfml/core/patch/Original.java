package io.github.cmdralph.fabricatedfml.core.patch;

import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * One of the game's methods, to copy from.
 *
 * <p>Fabric Loader puts calls of its own into a few methods before any mixin is applied, so a method may have more in it
 * than it had when the recipes were written. A <i>fingerprint</i> tells whether the rest is the same.
 *
 * @param starts where each instruction the recipes know begins now, and at last the end. What was added goes with the
 *               instruction before it, or with the first; where something jumps to it, with the one behind it
 */
record Original(MethodNode method, int[] starts) {
	/** Bits of each character: a class file keeps those from 1 to 127 in one byte. */
	private static final int BITS = 7;
	private static final int PER_INSTRUCTION = 2;

	/** The method as it is. */
	static Original of(MethodNode method) {
		int[] starts = new int[Recipe.code(method).size() + 1];
		for (int i = 0; i < starts.length; i++) starts[i] = i;
		return new Original(method, starts);
	}

	/** What a method's code is known by: its number of variables, then two characters for each instruction. */
	static String fingerprint(MethodNode method) {
		StringBuilder print = new StringBuilder();
		append(method.maxLocals, print);
		for (AbstractInsnNode insn : Recipe.code(method)) append(token(insn).hashCode() * 0x9E3779B9 >>> 32 - PER_INSTRUCTION * BITS, print);
		return print.toString();
	}

	private static void append(int value, StringBuilder print) {
		for (int i = PER_INSTRUCTION - 1; i >= 0; i--) {
			int bits = value >> i * BITS & (1 << BITS) - 1;
			print.append((char) (bits == 0 ? 1 : bits));
		}
	}

	/**
	 * The method with where the instructions of a fingerprint are in it; {@code null} when it isn't the same method, but for
	 * one run of instructions put into it that needs no more variables and runs straight through.
	 */
	static Original find(MethodNode method, String fingerprint) {
		return find(method, fingerprint(method), fingerprint);
	}

	/** @param now the method's own fingerprint, for those who have it */
	static Original find(MethodNode method, String now, String fingerprint) {
		if (now.equals(fingerprint)) return of(method);
		int known = fingerprint.length() / PER_INSTRUCTION - 1;
		int more = now.length() / PER_INSTRUCTION - 1 - known;
		if (more <= 0 || !now.regionMatches(0, fingerprint, 0, PER_INSTRUCTION)) return null;
		int same = 0;
		while (same < known && now.regionMatches((same + 1) * PER_INSTRUCTION, fingerprint, (same + 1) * PER_INSTRUCTION, PER_INSTRUCTION)) same++;
		int rest = (same + 1) * PER_INSTRUCTION;
		if (!now.endsWith(fingerprint.substring(rest))) return null;
		List<AbstractInsnNode> code = Recipe.code(method);
		if (!isStraight(code.subList(same, same + more))) return null;
		// What is jumped to has a frame. A run behind one runs whichever way that is reached, so a copy that begins there,
		// where the recipe has the frame, takes it along.
		int first = same < known && hasFrame(code.get(same)) ? same + 1 : same;
		int[] starts = new int[known + 1];
		for (int i = 0; i <= known; i++) starts[i] = i == 0 || i < first ? i : i + more;
		return new Original(method, starts);
	}

	/** Whether each of these instructions can only be followed by the next: a copy takes no frames along. */
	private static boolean isStraight(List<AbstractInsnNode> run) {
		for (int i = 0; i < run.size(); i++) {
			AbstractInsnNode insn = run.get(i);
			if (insn instanceof JumpInsnNode || insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode) return false;
			if (i > 0 && hasFrame(insn)) return false;
		}
		return true;
	}

	/** Whether there is a frame between an instruction and the one before it. */
	private static boolean hasFrame(AbstractInsnNode insn) {
		for (AbstractInsnNode before = insn.getPrevious(); before != null && before.getOpcode() < 0; before = before.getPrevious()) {
			if (before instanceof FrameNode) return true;
		}
		return false;
	}

	/** An instruction but for where it jumps. A class tweaker makes calls of methods it opens virtual. */
	private static String token(AbstractInsnNode insn) {
		int opcode = insn.getOpcode() == Opcodes.INVOKESPECIAL ? Opcodes.INVOKEVIRTUAL : insn.getOpcode();
		String operands = "";
		if (insn instanceof VarInsnNode variable) operands = String.valueOf(variable.var);
		else if (insn instanceof IincInsnNode iinc) operands = iinc.var + " " + iinc.incr;
		else if (insn instanceof IntInsnNode value) operands = String.valueOf(value.operand);
		else if (insn instanceof TypeInsnNode type) operands = type.desc;
		else if (insn instanceof FieldInsnNode field) operands = field.owner + "." + field.name + ":" + field.desc;
		else if (insn instanceof MethodInsnNode call) operands = call.owner + "." + call.name + call.desc;
		else if (insn instanceof LdcInsnNode constant) operands = constant.cst.toString();
		else if (insn instanceof MultiANewArrayInsnNode array) operands = array.desc + " " + array.dims;
		else if (insn instanceof TableSwitchInsnNode table) operands = table.min + " " + table.max;
		else if (insn instanceof LookupSwitchInsnNode lookup) operands = lookup.keys.toString();
		else if (insn instanceof InvokeDynamicInsnNode dynamic) operands = dynamic.name + dynamic.desc + dynamic.bsm + List.of(dynamic.bsmArgs);
		return opcode + " " + operands;
	}
}
