package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Which variable slots of a method may still be read, at each instruction. A frame of a recipe declares only those: the
 * slot of a variable that is read no more may hold another by then.
 */
final class Liveness {
	private final BitSet[] live;

	Liveness(MethodNode method) {
		AbstractInsnNode[] code = method.instructions.toArray();
		List<List<Integer>> next = new ArrayList<>(code.length);
		for (int i = 0; i < code.length; i++) next.add(successors(method, code[i], i, code.length));
		for (TryCatchBlockNode block : method.tryCatchBlocks) {
			int handler = method.instructions.indexOf(block.handler);
			for (int i = method.instructions.indexOf(block.start); i < method.instructions.indexOf(block.end); i++) next.get(i).add(handler);
		}
		live = new BitSet[code.length];
		for (int i = 0; i < live.length; i++) live[i] = new BitSet();
		for (boolean changed = true; changed;) {
			changed = false;
			for (int i = code.length - 1; i >= 0; i--) {
				BitSet now = new BitSet();
				for (int successor : next.get(i)) now.or(live[successor]);
				int opcode = code[i].getOpcode();
				if (code[i] instanceof VarInsnNode var) {
					if (opcode >= Opcodes.ISTORE && opcode <= Opcodes.ASTORE) now.clear(var.var);
					else now.set(var.var);
				} else if (code[i] instanceof IincInsnNode iinc) {
					now.set(iinc.var);
				}
				if (!now.equals(live[i])) {
					live[i] = now;
					changed = true;
				}
			}
		}
	}

	private static List<Integer> successors(MethodNode method, AbstractInsnNode insn, int at, int length) {
		List<Integer> next = new ArrayList<>();
		int opcode = insn.getOpcode();
		if (insn instanceof JumpInsnNode jump) {
			next.add(method.instructions.indexOf(jump.label));
		} else if (insn instanceof TableSwitchInsnNode table) {
			next.add(method.instructions.indexOf(table.dflt));
			table.labels.forEach(label -> next.add(method.instructions.indexOf(label)));
		} else if (insn instanceof LookupSwitchInsnNode lookup) {
			next.add(method.instructions.indexOf(lookup.dflt));
			lookup.labels.forEach(label -> next.add(method.instructions.indexOf(label)));
		}
		boolean ends = opcode == Opcodes.GOTO || opcode == Opcodes.ATHROW || opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN
				|| insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode;
		if (!ends && at + 1 < length) next.add(at + 1);
		return next;
	}

	/** Whether a slot may be read at or after an instruction, before it is stored again. */
	boolean isRead(int insn, int slot) {
		return live[insn].get(slot);
	}
}
