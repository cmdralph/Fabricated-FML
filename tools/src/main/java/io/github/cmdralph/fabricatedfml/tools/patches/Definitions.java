package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.Interpreter;
import org.objectweb.asm.tree.analysis.Value;

/** Which instructions may have stored what a local variable holds, at each instruction of a method. */
final class Definitions {
	/**
	 * @param stores the storing instructions by their place in the code; a parameter's slot counts as {@code -1 - slot}
	 */
	record Variable(BasicValue type, Set<Integer> stores) implements Value {
		@Override
		public int getSize() {
			return type.getSize();
		}
	}

	private static final class Reader extends Interpreter<Variable> {
		private final BasicInterpreter types = new BasicInterpreter();
		private final MethodNode method;

		Reader(MethodNode method) {
			super(Opcodes.ASM9);
			this.method = method;
		}

		private static Variable stack(BasicValue type) {
			return type == null ? null : new Variable(type, Set.of());
		}

		private Variable stored(AbstractInsnNode insn, BasicValue type) {
			return new Variable(type, Set.of(method.instructions.indexOf(insn)));
		}

		@Override
		public Variable newValue(Type type) {
			return stack(types.newValue(type));
		}

		@Override
		public Variable newParameterValue(boolean isInstanceMethod, int local, Type type) {
			return new Variable(types.newValue(type), Set.of(-1 - local));
		}

		@Override
		public Variable newOperation(AbstractInsnNode insn) throws AnalyzerException {
			return stack(types.newOperation(insn));
		}

		@Override
		public Variable copyOperation(AbstractInsnNode insn, Variable value) {
			int opcode = insn.getOpcode();
			return opcode >= Opcodes.ISTORE && opcode <= Opcodes.ASTORE ? stored(insn, value.type()) : stack(value.type());
		}

		@Override
		public Variable unaryOperation(AbstractInsnNode insn, Variable value) throws AnalyzerException {
			return insn.getOpcode() == Opcodes.IINC ? stored(insn, value.type()) : stack(types.unaryOperation(insn, value.type()));
		}

		@Override
		public Variable binaryOperation(AbstractInsnNode insn, Variable first, Variable second) throws AnalyzerException {
			return stack(types.binaryOperation(insn, first.type(), second.type()));
		}

		@Override
		public Variable ternaryOperation(AbstractInsnNode insn, Variable first, Variable second, Variable third) {
			return null;
		}

		@Override
		public Variable naryOperation(AbstractInsnNode insn, List<? extends Variable> values) throws AnalyzerException {
			return stack(types.naryOperation(insn, values.stream().map(Variable::type).toList()));
		}

		@Override
		public void returnOperation(AbstractInsnNode insn, Variable value, Variable expected) {
		}

		@Override
		public Variable merge(Variable one, Variable other) {
			if (one.equals(other)) return one;
			BasicValue type = types.merge(one.type(), other.type());
			if (type.equals(one.type()) && one.stores().containsAll(other.stores())) return one;
			Set<Integer> stores = new TreeSet<>(one.stores());
			stores.addAll(other.stores());
			return new Variable(type, stores);
		}
	}

	private final Frame<Variable>[] frames;

	Definitions(String owner, MethodNode method) throws AnalyzerException {
		frames = new Analyzer<>(new Reader(method)).analyze(owner, method);
	}

	/** Whether every way to an instruction leaves a value of one kind in a slot. */
	boolean holds(int insn, int slot) {
		return insn < frames.length && frames[insn] != null && slot < frames[insn].getLocals()
				&& !BasicValue.UNINITIALIZED_VALUE.equals(frames[insn].getLocal(slot).type());
	}

	/** The stores that may have filled a slot before an instruction; none when it holds nothing or can't be reached. */
	Set<Integer> before(int insn, int slot) {
		if (insn >= frames.length || frames[insn] == null || slot >= frames[insn].getLocals()) return Set.of();
		return frames[insn].getLocal(slot).stores();
	}
}
