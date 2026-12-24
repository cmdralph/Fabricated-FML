package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Interpreter;
import org.objectweb.asm.tree.analysis.Value;

/**
 * Which fields a method changes without assigning them: it calls something that changes what a collection it got from
 * the field holds, or hands the collection to an event for others to fill.
 */
final class Mutations {
	private static final Set<String> MUTATORS = Set.of("add", "addAll", "addFirst", "addLast", "push", "pop", "put", "putAll",
			"putIfAbsent", "remove", "removeAll", "removeIf", "retainAll", "removeFirst", "removeLast", "clear", "set", "offer", "poll",
			"compute", "computeIfAbsent", "computeIfPresent", "merge", "incrementAndGet", "getAndIncrement", "decrementAndGet",
			"getAndDecrement", "addAndGet", "getAndSet", "compareAndSet", "increment", "decrement", "enqueue", "dequeue");

	/** A value on the stack or in a variable, with the fields it may come from. */
	private record Origin(int size, Set<String> fields) implements Value {
		@Override
		public int getSize() {
			return size;
		}
	}

	private Mutations() {
	}

	/**
	 * @param owner   the method's class
	 * @param game    tells which objects can be changed, and which fields' collections a call hands out
	 * @param isEvent whether a class is an event of the platform's
	 * @return the fields changed, each as {@code owner.name:desc} with the owner the instruction names
	 */
	static Set<String> of(String owner, MethodNode method, Game game, Predicate<String> isEvent) {
		return follow(owner, method, new Follower(game::isMutable, isEvent, game::handedOut)).changed;
	}

	/** As {@link #of}, without the collections that a call hands out: only what the method takes from a field itself. */
	static Set<String> own(String owner, MethodNode method, Game game, Predicate<String> isEvent) {
		return follow(owner, method, new Follower(game::isMutable, isEvent, call -> Set.of())).changed;
	}

	/** The fields whose collection a method returns, or a part of it, named as in {@link #of}. */
	static Set<String> returned(String owner, MethodNode method, Predicate<String> mutable) {
		return follow(owner, method, new Follower(mutable, type -> false, call -> Set.of())).returned;
	}

	private static Follower follow(String owner, MethodNode method, Follower follower) {
		if (method.instructions.size() == 0) return follower;
		try {
			new Analyzer<>(follower).analyze(owner, method);
		} catch (AnalyzerException e) {
			// The build's own inputs are classes a compiler made.
			throw new IllegalStateException("Can't follow the values of " + owner + "#" + method.name + method.desc, e);
		}
		return follower;
	}

	private static final class Follower extends Interpreter<Origin> {
		final Set<String> changed = new HashSet<>();
		final Set<String> returned = new HashSet<>();
		private final Predicate<String> mutable;
		private final Predicate<String> isEvent;
		private final Function<MethodInsnNode, Set<String>> handedOut;

		Follower(Predicate<String> mutable, Predicate<String> isEvent, Function<MethodInsnNode, Set<String>> handedOut) {
			super(Opcodes.ASM9);
			this.mutable = mutable;
			this.isEvent = isEvent;
			this.handedOut = handedOut;
		}

		private static Origin of(int size) {
			return new Origin(size, Set.of());
		}

		private static Origin field(FieldInsnNode field) {
			return new Origin(Type.getType(field.desc).getSize(), Set.of(field.owner + "." + field.name + ":" + field.desc));
		}

		@Override
		public Origin newValue(Type type) {
			if (type == Type.VOID_TYPE) return null;
			return of(type == null ? 1 : type.getSize());
		}

		@Override
		public Origin newOperation(AbstractInsnNode insn) {
			if (insn.getOpcode() == Opcodes.GETSTATIC) return field((FieldInsnNode) insn);
			int opcode = insn.getOpcode();
			boolean wide = opcode == Opcodes.LCONST_0 || opcode == Opcodes.LCONST_1 || opcode == Opcodes.DCONST_0 || opcode == Opcodes.DCONST_1
					|| insn instanceof org.objectweb.asm.tree.LdcInsnNode constant && (constant.cst instanceof Long || constant.cst instanceof Double);
			return of(wide ? 2 : 1);
		}

		@Override
		public Origin copyOperation(AbstractInsnNode insn, Origin value) {
			return value;
		}

		@Override
		public Origin unaryOperation(AbstractInsnNode insn, Origin value) {
			int opcode = insn.getOpcode();
			if (opcode == Opcodes.GETFIELD) return field((FieldInsnNode) insn);
			if (opcode == Opcodes.CHECKCAST) return value;
			boolean wide = opcode == Opcodes.LNEG || opcode == Opcodes.DNEG || opcode == Opcodes.I2L || opcode == Opcodes.I2D
					|| opcode == Opcodes.L2D || opcode == Opcodes.F2L || opcode == Opcodes.F2D || opcode == Opcodes.D2L;
			return of(wide ? 2 : 1);
		}

		@Override
		public Origin binaryOperation(AbstractInsnNode insn, Origin first, Origin second) {
			int opcode = insn.getOpcode();
			boolean wide = opcode == Opcodes.LALOAD || opcode == Opcodes.DALOAD || opcode == Opcodes.LADD || opcode == Opcodes.DADD
					|| opcode == Opcodes.LSUB || opcode == Opcodes.DSUB || opcode == Opcodes.LMUL || opcode == Opcodes.DMUL
					|| opcode == Opcodes.LDIV || opcode == Opcodes.DDIV || opcode == Opcodes.LREM || opcode == Opcodes.DREM
					|| opcode == Opcodes.LSHL || opcode == Opcodes.LSHR || opcode == Opcodes.LUSHR || opcode == Opcodes.LAND
					|| opcode == Opcodes.LOR || opcode == Opcodes.LXOR;
			return of(wide ? 2 : 1);
		}

		@Override
		public Origin ternaryOperation(AbstractInsnNode insn, Origin first, Origin second, Origin third) {
			return of(1);
		}

		@Override
		public Origin naryOperation(AbstractInsnNode insn, List<? extends Origin> values) {
			if (insn instanceof MethodInsnNode call) return call(call, values);
			if (insn instanceof InvokeDynamicInsnNode dynamic) {
				// A method reference bound to a collection, such as list::add handed to a forEach.
				for (Object argument : dynamic.bsmArgs) {
					if (argument instanceof Handle handle && MUTATORS.contains(handle.getName()) && mutable.test(handle.getOwner())
							&& !values.isEmpty()) {
						changed.addAll(values.get(0).fields());
					}
				}
				return of(Type.getReturnType(dynamic.desc).getSize());
			}
			return of(1);
		}

		private Origin call(MethodInsnNode call, List<? extends Origin> values) {
			boolean onObject = call.getOpcode() != Opcodes.INVOKESTATIC;
			if (onObject && MUTATORS.contains(call.name) && mutable.test(call.owner)) changed.addAll(values.get(0).fields());
			if (call.name.equals("<init>") && isEvent.test(call.owner)) {
				values.subList(1, values.size()).forEach(value -> changed.addAll(value.fields()));
			}
			Type returned = Type.getReturnType(call.desc);
			if (returned == Type.VOID_TYPE) return null;
			// What a collection hands out, such as the list under a key, is still a part of it.
			boolean part = onObject && returned.getSort() == Type.OBJECT && mutable.test(call.owner);
			return new Origin(returned.getSize(), part ? values.get(0).fields() : handedOut.apply(call));
		}

		@Override
		public void returnOperation(AbstractInsnNode insn, Origin value, Origin expected) {
			returned.addAll(value.fields());
		}

		@Override
		public Origin merge(Origin first, Origin second) {
			if (first.equals(second)) return first;
			Set<String> fields = new HashSet<>(first.fields());
			fields.addAll(second.fields());
			Origin merged = new Origin(Math.min(first.size(), second.size()), Set.copyOf(fields));
			return merged.equals(first) ? first : merged;
		}
	}
}
