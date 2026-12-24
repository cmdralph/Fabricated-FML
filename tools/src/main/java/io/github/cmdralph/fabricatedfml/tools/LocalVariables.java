package io.github.cmdralph.fabricatedfml.tools;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

/**
 * The variables of a method. The loads and stores that a value goes between are of one variable, whatever slot a compiler
 * gave it: two that share a slot one after the other are two, a parameter's slot used again for something else included.
 */
final class LocalVariables {
	private final Map<AbstractInsnNode, AbstractInsnNode> parents = new IdentityHashMap<>();
	/** What stands for the value each parameter comes in with. */
	private final Map<AbstractInsnNode, Integer> parameters = new IdentityHashMap<>();

	private LocalVariables() {
	}

	/**
	 * The variable of each load, store and increment: the slot as an {@link Integer} for a parameter's, else an instruction
	 * that stands for the variable.
	 */
	static Map<AbstractInsnNode, Object> of(String owner, MethodNode method) {
		return new LocalVariables().read(owner, method);
	}

	private Map<AbstractInsnNode, Object> read(String owner, MethodNode method) {
		Frame<SourceValue>[] frames = analyse(owner, method);
		AbstractInsnNode[] code = method.instructions.toArray();
		for (int i = 0; i < code.length; i++) {
			int var = read(code[i]);
			if (var < 0 || frames[i] == null) continue;
			for (AbstractInsnNode source : frames[i].getLocal(var).insns) join(code[i], source);
		}
		Map<AbstractInsnNode, Integer> slots = new IdentityHashMap<>();
		parameters.forEach((source, slot) -> slots.put(root(source), slot));
		Map<AbstractInsnNode, Object> variables = new IdentityHashMap<>();
		for (AbstractInsnNode insn : code) {
			if (!(insn instanceof VarInsnNode) && !(insn instanceof IincInsnNode)) continue;
			AbstractInsnNode root = root(insn);
			Integer slot = slots.get(root);
			variables.put(insn, slot != null ? slot : root);
		}
		return variables;
	}

	/** The slot an instruction reads, or -1. */
	private static int read(AbstractInsnNode insn) {
		if (insn instanceof IincInsnNode iinc) return iinc.var;
		return insn instanceof VarInsnNode var && var.getOpcode() >= Opcodes.ILOAD && var.getOpcode() <= Opcodes.ALOAD ? var.var : -1;
	}

	private Frame<SourceValue>[] analyse(String owner, MethodNode method) {
		Map<Integer, AbstractInsnNode> markers = new HashMap<>();
		SourceInterpreter interpreter = new SourceInterpreter(Opcodes.ASM9) {
			@Override
			public SourceValue newParameterValue(boolean isInstanceMethod, int local, Type type) {
				AbstractInsnNode marker = markers.computeIfAbsent(local, slot -> new InsnNode(Opcodes.NOP));
				parameters.put(marker, local);
				return new SourceValue(type.getSize(), Set.copyOf(List.of(marker)));
			}
		};
		try {
			return new Analyzer<>(interpreter).analyze(owner, method);
		} catch (AnalyzerException e) {
			throw new IllegalStateException("Can't follow the variables of " + owner + "#" + method.name + method.desc, e);
		}
	}

	private AbstractInsnNode root(AbstractInsnNode insn) {
		AbstractInsnNode parent = parents.get(insn);
		if (parent == null) return insn;
		AbstractInsnNode root = root(parent);
		parents.put(insn, root);
		return root;
	}

	private void join(AbstractInsnNode one, AbstractInsnNode other) {
		AbstractInsnNode first = root(one);
		AbstractInsnNode second = root(other);
		if (first != second) parents.put(first, second);
	}
}
