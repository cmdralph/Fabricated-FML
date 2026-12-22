package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;

/**
 * The first value a platform's field gets in vanilla's constructors or the static initialiser, when it is one a mixin can be
 * given: computed in one piece from nothing, or from what the constructor was given.
 *
 * @param simple     false when the field gets a value in another way
 * @param value      the instructions that put the value on the stack; empty when the field's own default is right
 * @param afterwards the same for values that need the constructor's parameters, by its descriptor, with the place of the
 *                   store among the constructor's instructions
 */
record FieldValues(boolean simple, List<AbstractInsnNode> value, Map<String, Placed> afterwards) {
	private static final FieldValues NONE = new FieldValues(true, List.of(), Map.of());
	private static final FieldValues COMPUTED = new FieldValues(false, List.of(), Map.of());

	record Placed(int place, List<AbstractInsnNode> value) {
	}

	/**
	 * What objects made with vanilla's constructors start with on the platform: each is followed through those it hands
	 * over to. Where the platform replaced a constructor of vanilla's, a source's field initialiser still shows, being
	 * compiled into every constructor that doesn't hand over.
	 *
	 * @param vanilla  the class with its code; its constructors are the ones a mixin's values go into
	 * @param declared whether the source gives the value where it declares the field, not in a constructor
	 */
	static FieldValues of(ClassNode vanilla, ClassNode patched, FieldNode field, boolean declared) {
		Map<String, MethodNode> constructors = new TreeMap<>();
		for (MethodNode method : vanilla.methods) {
			if (method.name.equals("<init>")) constructors.put(method.desc, method);
		}
		FieldValues first = first(patched, field, constructors.keySet());
		if ((field.access & Opcodes.ACC_STATIC) != 0) return first;
		// A constructor's statement that passes the object on expects what the statements before it set.
		boolean early = !declared && first.value.stream().anyMatch(Expression::isThis);
		return first.simple && !early ? reassigned(patched, field, constructors, first) : afterwards(vanilla, patched, field, constructors);
	}

	/** Adds the values that constructors set after they handed over to the one with the first value. */
	private static FieldValues reassigned(ClassNode patched, FieldNode field, Map<String, MethodNode> constructors, FieldValues first) {
		Map<String, Placed> values = new TreeMap<>();
		for (Map.Entry<String, MethodNode> constructor : constructors.entrySet()) {
			MethodNode method = constructor(patched, constructor.getKey());
			if (method == null || handsOverTo(patched, method) == null || puts(patched, method, field).isEmpty()) continue;
			Placed last = placed(patched, method, field, constructor.getValue());
			if (last == null) return COMPUTED;
			values.put(constructor.getKey(), last);
		}
		return values.isEmpty() ? first : new FieldValues(true, first.value, values);
	}

	/** Values the constructors compute from their parameters: they can be set when the constructor is done. */
	private static FieldValues afterwards(ClassNode vanilla, ClassNode patched, FieldNode field, Map<String, MethodNode> constructors) {
		Map<String, Placed> values = new TreeMap<>();
		for (Map.Entry<String, MethodNode> constructor : constructors.entrySet()) {
			MethodNode method = constructor(patched, constructor.getKey());
			if (method == null) return COMPUTED;
			if (puts(patched, method, field).isEmpty()) {
				// The one it hands over to sets the field, if vanilla's hands over to the same.
				MethodInsnNode next = handsOverTo(patched, method);
				MethodInsnNode before = handsOverTo(vanilla, constructor.getValue());
				if ((next == null) != (before == null) || next != null && !next.desc.equals(before.desc)) return COMPUTED;
				continue;
			}
			Placed placed = placed(patched, method, field, constructor.getValue());
			if (placed == null) return COMPUTED;
			values.put(constructor.getKey(), placed);
		}
		return new FieldValues(true, List.of(), values);
	}

	private static MethodNode constructor(ClassNode owner, String desc) {
		return owner.methods.stream().filter(method -> method.name.equals("<init>") && method.desc.equals(desc)).findFirst().orElse(null);
	}

	/** The one value a constructor sets, or null; also when it takes other things than vanilla's under the same descriptor. */
	private static Placed placed(ClassNode owner, MethodNode method, FieldNode field, MethodNode vanilla) {
		if (!Objects.equals(method.signature, vanilla.signature)) return null;
		List<FieldInsnNode> puts = puts(owner, method, field);
		List<AbstractInsnNode> value = puts.size() == 1 ? value(owner, method, puts.get(0), true) : null;
		return value == null ? null : new Placed(method.instructions.indexOf(puts.get(0)), value);
	}

	private static FieldValues first(ClassNode patched, FieldNode field, Set<String> constructors) {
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
			if (!here.simple || agreed != null && !canonical(owner, agreed).equals(canonical(owner, here))) return COMPUTED;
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
		List<AbstractInsnNode> value = puts.size() == 1 ? value(owner, method, puts.get(0), false) : null;
		if (value == null) return COMPUTED;
		return isDefault(value) ? NONE : new FieldValues(true, value, Map.of());
	}

	/** The instructions that compute what is stored, or null when they aren't in one piece or not always run. */
	private static List<AbstractInsnNode> value(ClassNode owner, MethodNode method, FieldInsnNode put, boolean parameters) {
		if (filledLater(method, put)) return null;
		List<AbstractInsnNode> value = Expression.of(owner, method, put, parameters);
		return value == null || conditional(method, method.instructions.indexOf(value.get(0)), method.instructions.indexOf(put)) ? null : value;
	}

	/**
	 * Whether a later statement uses the field for its own sake, as {@code MAP.put(...)} does: the value alone would lack
	 * what that does to it. Reading it for another field's value is no such use.
	 */
	private static boolean filledLater(MethodNode method, FieldInsnNode put) {
		boolean read = false;
		for (AbstractInsnNode insn = put.getNext(); insn != null; insn = insn.getNext()) {
			if (insn instanceof FieldInsnNode field) {
				boolean store = field.getOpcode() == Opcodes.PUTSTATIC || field.getOpcode() == Opcodes.PUTFIELD;
				if (store) read = false;
				else read |= field.owner.equals(put.owner) && field.name.equals(put.name) && field.desc.equals(put.desc);
			} else if (read && (insn.getOpcode() == Opcodes.POP || insn.getOpcode() == Opcodes.POP2
					|| insn instanceof MethodInsnNode call && !call.name.equals("<init>") && call.desc.endsWith(")V"))) {
				return true;
			}
		}
		return false;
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

	static boolean isDefault(List<AbstractInsnNode> value) {
		int opcode = value.get(0).getOpcode();
		return value.size() == 1 && (opcode == Opcodes.ACONST_NULL || opcode == Opcodes.ICONST_0 || opcode == Opcodes.LCONST_0 || opcode == Opcodes.FCONST_0
				|| opcode == Opcodes.DCONST_0);
	}

	private static List<String> canonical(ClassNode owner, FieldValues values) {
		MethodNode code = new MethodNode(0, "value", "()V", null, null);
		values.value.forEach(insn -> code.instructions.add(insn.clone(Map.of())));
		return CanonicalCode.withoutLocals(owner, code);
	}
}
