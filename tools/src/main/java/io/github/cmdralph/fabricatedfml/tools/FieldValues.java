package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * The first value a platform's field gets in vanilla's constructors or the static initialiser, when it is one a mixin can be
 * given: a constant, one read from a static field, or a new object made of nothing.
 *
 * @param simple false when the field gets a value in another way
 * @param value  the instructions that put the value on the stack; empty when the field's own default is right
 */
record FieldValues(boolean simple, List<AbstractInsnNode> value) {
	private static final FieldValues NONE = new FieldValues(true, List.of());
	private static final FieldValues COMPUTED = new FieldValues(false, List.of());

	/**
	 * What objects made with vanilla's constructors start with on the platform: each is followed through those it hands
	 * over to. Where the platform replaced a constructor of vanilla's, a source's field initialiser still shows, being
	 * compiled into every constructor that doesn't hand over.
	 *
	 * @param constructors the descriptors of vanilla's constructors, the ones a mixin's values go into
	 */
	static FieldValues of(ClassNode patched, FieldNode field, Set<String> constructors) {
		if ((field.access & Opcodes.ACC_STATIC) != 0) {
			if (field.value != null) return NONE;
			return agreed(patched, patched.methods.stream().filter(method -> method.name.equals("<clinit>")).toList(), field);
		}
		Map<String, MethodNode> declared = new LinkedHashMap<>();
		for (MethodNode method : patched.methods) {
			if (method.name.equals("<init>")) declared.put(method.desc, method);
		}
		if (declared.values().stream().allMatch(method -> puts(patched, method, field).isEmpty())) return NONE;
		List<MethodNode> ends = new ArrayList<>();
		boolean replaced = false;
		boolean assignedAfterwards = false;
		for (String desc : constructors.stream().sorted().toList()) {
			MethodNode method = declared.get(desc);
			if (method == null) {
				replaced = true;
				continue;
			}
			MethodInsnNode next = handsOverTo(patched, method);
			while (next != null && declared.containsKey(next.desc)) {
				assignedAfterwards |= !puts(patched, method, field).isEmpty();
				method = declared.get(next.desc);
				next = handsOverTo(patched, method);
			}
			ends.add(method);
		}
		if (replaced) {
			declared.values().stream().filter(method -> handsOverTo(patched, method) == null && !ends.contains(method)).forEach(ends::add);
		}
		// A value given only after handing over is one a mixin's initialiser has no part in.
		if (assignedAfterwards && ends.stream().allMatch(method -> puts(patched, method, field).isEmpty())) return COMPUTED;
		return agreed(patched, ends, field);
	}

	/** The one simple value all of these give the field, {@link #NONE} when none assigns it. */
	private static FieldValues agreed(ClassNode owner, List<MethodNode> initialisers, FieldNode field) {
		if (initialisers.stream().allMatch(method -> puts(owner, method, field).isEmpty())) return NONE;
		FieldValues agreed = null;
		for (MethodNode method : initialisers) {
			FieldValues here = value(owner, method, field);
			if (!here.simple || agreed != null && !describe(agreed).equals(describe(here))) return COMPUTED;
			agreed = here;
		}
		return agreed;
	}

	private static List<FieldInsnNode> puts(ClassNode owner, MethodNode method, FieldNode field) {
		int opcode = (field.access & Opcodes.ACC_STATIC) != 0 ? Opcodes.PUTSTATIC : Opcodes.PUTFIELD;
		List<FieldInsnNode> puts = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FieldInsnNode put && put.getOpcode() == opcode && put.owner.equals(owner.name) && put.name.equals(field.name)
					&& put.desc.equals(field.desc)) {
				puts.add(put);
			}
		}
		return puts;
	}

	/** The {@code this(...)} call of a constructor, or null when it calls {@code super(...)}. */
	static MethodInsnNode handsOverTo(ClassNode owner, MethodNode method) {
		MethodInsnNode call = References.constructorCall(method);
		return call != null && call.owner.equals(owner.name) ? call : null;
	}

	private static FieldValues value(ClassNode owner, MethodNode method, FieldNode field) {
		List<FieldInsnNode> puts = puts(owner, method, field);
		if (puts.size() != 1) return COMPUTED;
		AbstractInsnNode put = puts.get(0);
		List<AbstractInsnNode> value = new ArrayList<>();
		AbstractInsnNode last = before(put);
		if (last instanceof MethodInsnNode call && call.name.equals("<init>") && call.desc.equals("()V") && !NestedClasses.isNumbered(call.owner)) {
			AbstractInsnNode copy = before(call);
			AbstractInsnNode made = copy == null ? null : before(copy);
			if (copy == null || copy.getOpcode() != Opcodes.DUP || !(made instanceof TypeInsnNode type) || !type.desc.equals(call.owner)) {
				return COMPUTED;
			}
			value.addAll(List.of(made, copy, call));
		} else if (last != null && isConstant(last)) {
			value.add(last);
		} else {
			return COMPUTED;
		}
		AbstractInsnNode first = value.get(0);
		if ((field.access & Opcodes.ACC_STATIC) == 0) {
			AbstractInsnNode self = before(first);
			if (!(self instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD && load.var == 0)) return COMPUTED;
			first = self;
		}
		if (conditional(method, method.instructions.indexOf(first), method.instructions.indexOf(put))) return COMPUTED;
		return isDefault(value) ? NONE : new FieldValues(true, value);
	}

	private static AbstractInsnNode before(AbstractInsnNode insn) {
		AbstractInsnNode previous = insn.getPrevious();
		// Labels and line numbers have no opcode; a jump to one of them is caught by conditional().
		while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
		return previous;
	}

	/** Whether a jump can skip the instructions between two places, or lands among them. */
	private static boolean conditional(MethodNode method, int first, int last) {
		for (AbstractInsnNode insn : method.instructions) {
			List<LabelNode> targets = new ArrayList<>();
			if (insn instanceof JumpInsnNode jump) targets.add(jump.label);
			else if (insn instanceof TableSwitchInsnNode table) {
				targets.addAll(table.labels);
				targets.add(table.dflt);
			} else if (insn instanceof LookupSwitchInsnNode lookup) {
				targets.addAll(lookup.labels);
				targets.add(lookup.dflt);
			}
			int from = method.instructions.indexOf(insn);
			for (LabelNode target : targets) {
				int to = method.instructions.indexOf(target);
				if (to > first && to <= last || from < first && to > last) return true;
			}
		}
		return false;
	}

	private static boolean isConstant(AbstractInsnNode insn) {
		int opcode = insn.getOpcode();
		return opcode >= Opcodes.ACONST_NULL && opcode <= Opcodes.DCONST_1 || insn instanceof IntInsnNode && opcode != Opcodes.NEWARRAY
				|| insn instanceof LdcInsnNode || opcode == Opcodes.GETSTATIC;
	}

	static boolean isDefault(List<AbstractInsnNode> value) {
		int opcode = value.get(0).getOpcode();
		return opcode == Opcodes.ACONST_NULL || opcode == Opcodes.ICONST_0 || opcode == Opcodes.LCONST_0 || opcode == Opcodes.FCONST_0
				|| opcode == Opcodes.DCONST_0;
	}

	private static String describe(FieldValues values) {
		StringBuilder text = new StringBuilder();
		for (AbstractInsnNode insn : values.value) {
			text.append(insn.getOpcode());
			if (insn instanceof LdcInsnNode ldc) text.append(' ').append(ldc.cst);
			else if (insn instanceof IntInsnNode number) text.append(' ').append(number.operand);
			else if (insn instanceof TypeInsnNode type) text.append(' ').append(type.desc);
			else if (insn instanceof FieldInsnNode read) text.append(' ').append(read.owner).append('.').append(read.name);
			text.append(';');
		}
		return text.toString();
	}
}
