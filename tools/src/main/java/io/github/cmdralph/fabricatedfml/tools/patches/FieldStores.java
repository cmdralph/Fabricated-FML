package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;

/** Takes the statements that give some fields their values out of a method. */
final class FieldStores {
	private FieldStores() {
	}

	/**
	 * A copy of the method without the statements that store into these fields of its class. A statement starts where the
	 * stack was last empty and no jump leads from outside into it, or out of it.
	 *
	 * @param fields as {@code name:desc}
	 * @return null when such a store is no statement of its own
	 */
	static MethodNode without(String owner, MethodNode method, Set<String> fields) throws AnalyzerException {
		MethodNode copy = new MethodNode(method.access, method.name, method.desc, null, null);
		method.accept(copy);
		AbstractInsnNode[] code = copy.instructions.toArray();
		Frame<BasicValue>[] frames = new Analyzer<>(new BasicInterpreter()).analyze(owner, copy);
		List<int[]> statements = new ArrayList<>();
		for (int end = 0; end < code.length; end++) {
			if (!(code[end] instanceof FieldInsnNode put) || put.getOpcode() != Opcodes.PUTFIELD && put.getOpcode() != Opcodes.PUTSTATIC
					|| !put.owner.equals(owner) || !fields.contains(put.name + ":" + put.desc)) {
				continue;
			}
			int start = start(copy, code, frames, end);
			if (start < 0) return null;
			statements.add(new int[] {start, end});
		}
		for (int[] statement : statements) {
			for (int i = statement[0]; i <= statement[1]; i++) {
				if (code[i].getOpcode() >= 0 && copy.instructions.contains(code[i])) copy.instructions.remove(code[i]);
			}
		}
		return copy;
	}

	private static int start(MethodNode method, AbstractInsnNode[] code, Frame<BasicValue>[] frames, int end) {
		for (int start = end - 1; start >= 0; start--) {
			if (code[start].getOpcode() >= 0 && frames[start] != null && frames[start].getStackSize() == 0 && closed(method, code, start, end)) {
				return start;
			}
		}
		return -1;
	}

	/** Whether every jump stays on its side of the statement; one to its first instruction or past its last is fine. */
	private static boolean closed(MethodNode method, AbstractInsnNode[] code, int start, int end) {
		for (int from = 0; from < code.length; from++) {
			boolean inside = from >= start && from <= end;
			for (LabelNode label : targets(code[from])) {
				int to = method.instructions.indexOf(label);
				while (to < code.length && code[to].getOpcode() < 0) to++;
				if (inside ? to < start || to > next(code, end) : to > start && to <= end) return false;
			}
		}
		return true;
	}

	private static int next(AbstractInsnNode[] code, int end) {
		int next = end + 1;
		while (next < code.length && code[next].getOpcode() < 0) next++;
		return next;
	}

	private static List<LabelNode> targets(AbstractInsnNode insn) {
		List<LabelNode> targets = new ArrayList<>();
		if (insn instanceof JumpInsnNode jump) {
			targets.add(jump.label);
		} else if (insn instanceof TableSwitchInsnNode table) {
			targets.add(table.dflt);
			targets.addAll(table.labels);
		} else if (insn instanceof LookupSwitchInsnNode lookup) {
			targets.add(lookup.dflt);
			targets.addAll(lookup.labels);
		}
		return targets;
	}
}
