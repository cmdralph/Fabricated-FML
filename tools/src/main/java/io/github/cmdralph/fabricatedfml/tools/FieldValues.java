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
 * The first value a platform's field gets in the game's constructors or the static initialiser, when it is one that can be
 * repeated there: computed in one piece from nothing, or from what the constructor was given.
 *
 * @param simple false when the field gets a value in another way
 * @param uses   what the field gets where, in the game's methods that have to set it; none where its own default is right
 */
record FieldValues(boolean simple, List<Use> uses) {
	private static final String CLINIT = "<clinit>()V";
	private static final FieldValues COMPUTED = new FieldValues(false, List.of());

	/**
	 * @param method     the game's method that sets the field, as name and descriptor
	 * @param source     the platform's method the value is from; null where no method of it stores the value
	 * @param put        where the source stores it
	 * @param value      the instructions that put the value on the stack
	 * @param parameters whether they may use the method's parameters and what the object holds by then
	 * @param aligned    whether the source is the platform's own form of the method, so that its place says where
	 */
	record Use(String method, MethodNode source, FieldInsnNode put, List<AbstractInsnNode> value, boolean parameters, boolean aligned) {
	}

	/** The one value all the platform's constructors agree on; empty when the field's own default is right. */
	private record Agreed(boolean simple, List<AbstractInsnNode> value, MethodNode source, FieldInsnNode put) {
		private static final Agreed NONE = new Agreed(true, List.of(), null, null);
		private static final Agreed COMPUTED = new Agreed(false, List.of(), null, null);
	}

	/**
	 * What objects made with the game's constructors start with on the platform: each is followed through those it hands
	 * over to. Where the platform replaced a constructor of the game's, a source's field initialiser still shows, being
	 * compiled into every constructor that doesn't hand over.
	 *
	 * @param game     the game's class with its code; its constructors are the ones values go into
	 * @param declared whether the source gives the value where it declares the field, not in a constructor
	 */
	static FieldValues of(ClassNode game, ClassNode patched, FieldNode field, boolean declared) {
		Map<String, MethodNode> constructors = new TreeMap<>();
		for (MethodNode method : game.methods) {
			if (method.name.equals("<init>")) constructors.put(method.desc, method);
		}
		Agreed first = first(patched, field, constructors.keySet());
		if ((field.access & Opcodes.ACC_STATIC) != 0) {
			if (!first.simple) return COMPUTED;
			return new FieldValues(true, first.value.isEmpty() ? List.of()
					: List.of(new Use(CLINIT, first.source, first.put, first.value, false, true)));
		}
		// A constructor's statement that passes the object on expects what the statements before it set.
		boolean early = !declared && first.value.stream().anyMatch(Expression::isThis);
		return first.simple && !early ? declared(game, patched, field, constructors, first) : assigned(game, patched, field, constructors);
	}

	/** The one value in every constructor that doesn't hand over, and those that constructors set after they did. */
	private static FieldValues declared(ClassNode game, ClassNode patched, FieldNode field, Map<String, MethodNode> constructors,
			Agreed first) {
		List<Use> uses = new ArrayList<>();
		for (Map.Entry<String, MethodNode> constructor : constructors.entrySet()) {
			String key = "<init>" + constructor.getKey();
			MethodNode method = constructor(patched, constructor.getKey());
			if (!first.value.isEmpty() && handsOverTo(game, constructor.getValue()) == null) {
				List<FieldInsnNode> puts = method == null || handsOverTo(patched, method) != null ? List.of() : puts(patched, method, field);
				List<AbstractInsnNode> here = puts.size() == 1 ? value(patched, method, puts.get(0), false) : null;
				uses.add(here != null ? new Use(key, method, puts.get(0), here, false, true)
						: new Use(key, first.source, first.put, first.value, false, false));
			}
			if (method == null || handsOverTo(patched, method) == null || puts(patched, method, field).isEmpty()) continue;
			Use last = placed(game, patched, method, field, constructor.getValue());
			if (last == null) return COMPUTED;
			uses.add(last);
		}
		return new FieldValues(true, uses);
	}

	/** Values the constructors compute from their parameters: each is set where the platform's sets it. */
	private static FieldValues assigned(ClassNode game, ClassNode patched, FieldNode field, Map<String, MethodNode> constructors) {
		List<Use> uses = new ArrayList<>();
		for (Map.Entry<String, MethodNode> constructor : constructors.entrySet()) {
			MethodNode method = constructor(patched, constructor.getKey());
			if (method == null) return COMPUTED;
			if (puts(patched, method, field).isEmpty()) {
				// The one it hands over to sets the field, if the game's hands over to the same.
				if (!sameCall(game, constructor.getValue(), patched, method)) return COMPUTED;
				continue;
			}
			Use use = placed(game, patched, method, field, constructor.getValue());
			if (use == null) return COMPUTED;
			uses.add(use);
		}
		return new FieldValues(true, uses);
	}

	/** Whether both constructors hand over to the same one, or neither does. */
	private static boolean sameCall(ClassNode game, MethodNode theirs, ClassNode patched, MethodNode method) {
		MethodInsnNode next = handsOverTo(patched, method);
		MethodInsnNode before = handsOverTo(game, theirs);
		return next == null ? before == null : before != null && next.desc.equals(before.desc);
	}

	private static MethodNode constructor(ClassNode owner, String desc) {
		return owner.methods.stream().filter(method -> method.name.equals("<init>") && method.desc.equals(desc)).findFirst().orElse(null);
	}

	/** The one value a constructor sets, or null; also when it takes other things than the game's under the same descriptor. */
	private static Use placed(ClassNode game, ClassNode patched, MethodNode method, FieldNode field, MethodNode theirs) {
		if (!Objects.equals(method.signature, theirs.signature)) return null;
		List<FieldInsnNode> puts = puts(patched, method, field);
		List<AbstractInsnNode> value = puts.size() == 1 ? value(patched, method, puts.get(0), true) : null;
		return value == null ? null
				: new Use("<init>" + method.desc, method, puts.get(0), value, true, sameCall(game, theirs, patched, method));
	}

	private static Agreed first(ClassNode patched, FieldNode field, Set<String> constructors) {
		if ((field.access & Opcodes.ACC_STATIC) != 0) {
			if (field.value != null) return Agreed.NONE;
			return agreed(patched, patched.methods.stream().filter(method -> method.name.equals("<clinit>")).toList(), field);
		}
		Map<String, MethodNode> declared = new LinkedHashMap<>();
		for (MethodNode method : patched.methods) {
			if (method.name.equals("<init>")) declared.put(method.desc, method);
		}
		if (declared.values().stream().allMatch(method -> puts(patched, method, field).isEmpty())) return Agreed.NONE;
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
		// A value given only after handing over is not one that every object starts with.
		if (assignedAfterwards && ends.stream().allMatch(method -> puts(patched, method, field).isEmpty())) return Agreed.COMPUTED;
		return agreed(patched, ends, field);
	}

	/** The one simple value all of these give the field, {@link Agreed#NONE} when none assigns it. */
	private static Agreed agreed(ClassNode owner, List<MethodNode> initialisers, FieldNode field) {
		if (initialisers.stream().allMatch(method -> puts(owner, method, field).isEmpty())) return Agreed.NONE;
		Agreed agreed = null;
		for (MethodNode method : initialisers) {
			Agreed here = value(owner, method, field);
			if (!here.simple || agreed != null && !canonical(owner, agreed.value).equals(canonical(owner, here.value))) return Agreed.COMPUTED;
			agreed = here;
		}
		// A default needs no code.
		return agreed.value.isEmpty() ? Agreed.NONE : agreed;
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

	private static Agreed value(ClassNode owner, MethodNode method, FieldNode field) {
		List<FieldInsnNode> puts = puts(owner, method, field);
		List<AbstractInsnNode> value = puts.size() == 1 ? value(owner, method, puts.get(0), false) : null;
		if (value == null) return Agreed.COMPUTED;
		return new Agreed(true, isDefault(value) ? List.of() : value, method, puts.get(0));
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

	private static List<String> canonical(ClassNode owner, List<AbstractInsnNode> value) {
		MethodNode code = new MethodNode(0, "value", "()V", null, null);
		value.forEach(insn -> code.instructions.add(insn.clone(Map.of())));
		return CanonicalCode.withoutLocals(owner, code);
	}
}
