package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.RecordComponentNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * The components the platform adds to a record. The record's header is a line the patch changes, so they are taken by
 * what they are: a field and its accessor. The record's own list of components, {@code equals}, {@code hashCode} and
 * {@code toString} stay vanilla's.
 */
final class RecordComponents {
	/**
	 * What an object made with vanilla's constructor starts with.
	 *
	 * @param known false when it can't be given, with {@code why}
	 * @param value the instructions that compute it; empty when the field's own default is right
	 */
	private record First(boolean known, List<AbstractInsnNode> value, String why) {
		static First of(List<AbstractInsnNode> value) {
			return new First(true, value, null);
		}

		static First unknown(String why) {
			return new First(false, List.of(), why);
		}
	}

	private final ClassMembers members;

	RecordComponents(ClassMembers members) {
		this.members = members;
	}

	/** The names of the components the platform adds under a name vanilla has no field of. */
	static List<String> added(ClassNode vanilla, ClassNode patched) {
		if (vanilla.recordComponents == null || patched.recordComponents == null) return List.of();
		return patched.recordComponents.stream().map(component -> component.name)
				.filter(name -> vanilla.fields.stream().noneMatch(field -> field.name.equals(name))).toList();
	}

	/** Takes a component's field and accessor, or leaves both out. */
	void add(String name) {
		ClassNode patched = members.patched;
		FieldNode field = patched.fields.stream().filter(candidate -> candidate.name.equals(name)).findFirst().orElseThrow();
		MethodNode accessor = patched.methods.stream()
				.filter(method -> method.name.equals(name) && method.desc.equals("()" + field.desc)).findFirst().orElseThrow();
		String fieldKey = members.key(name + ":" + field.desc);
		String accessorKey = members.key(name + accessor.desc);
		List<MethodNode> code = References.withLambdas(patched, accessor);
		LeftOut refusal = null;
		Set<String> used = new java.util.TreeSet<>();
		java.util.Map<String, Set<String>> tables = new java.util.TreeMap<>();
		if (!isCompilers(accessor, field)) {
			members.collect(code, used, tables);
			refusal = members.patch.writesMethod(name, accessor.desc) ? members.refusal(accessorKey, accessor, code, used)
					: new LeftOut(accessorKey, LeftOut.Reason.NOT_WHOLLY_ADDED, null);
		}
		if (refusal == null) {
			String error = members.verify(code, used);
			if (error != null) refusal = new LeftOut(accessorKey, LeftOut.Reason.WOULD_NOT_VERIFY, error);
		}
		First first = first(name, field);
		List<ClassMembers.Insertion> insertions = new ArrayList<>();
		// Why the value can't be put into vanilla's constructors by itself; then their hooks may give it.
		String unvalued = first.known ? null : first.why;
		if (refusal == null && unvalued == null && !first.value.isEmpty()) unvalued = place(field, first.value, insertions);
		if (refusal == null && unvalued != null) {
			String obstacle = members.fill(field);
			if (obstacle != null) refusal = new LeftOut(accessorKey, LeftOut.Reason.NEEDS_INITIALISER, unvalued + "; " + obstacle);
		}
		if (refusal != null) {
			members.leftOut.add(refusal);
			members.leftOut.add(new LeftOut(fieldKey, refusal.reason(), refusal.detail()));
			return;
		}
		members.take(accessor, code, used, tables);
		members.accessors.put(name, accessor);
		if (unvalued != null) return;
		members.fields.add(field);
		members.initialise(name, insertions, insertions.isEmpty() ? List.of() : List.of(List.of(members.setter(field, "()V", first.value))));
	}

	/**
	 * Puts a component's value right after the call of every constructor of vanilla's that doesn't hand over: the platform's
	 * form of each does.
	 *
	 * @return why that can't be done in one of them, or null
	 */
	private String place(FieldNode field, List<AbstractInsnNode> value, List<ClassMembers.Insertion> insertions) {
		ClassNode game = members.game();
		int index = members.patched.recordComponents.stream().map(component -> component.name).toList().indexOf(field.name);
		for (MethodNode constructor : game.methods) {
			if (!constructor.name.equals("<init>") || FieldValues.handsOverTo(game, constructor) != null) continue;
			String key = constructor.name + constructor.desc;
			Placement.Result placed = members.place(new FieldValues.Use(key, null, null, value, false, false));
			if (placed.place() == null) return placed.why();
			insertions.add(new ClassMembers.Insertion(key, field.name, placed.place(), index, false, value));
		}
		return null;
	}

	/** Whether an accessor is the one a compiler writes: it returns the field. */
	private boolean isCompilers(MethodNode accessor, FieldNode field) {
		List<AbstractInsnNode> code = new ArrayList<>();
		for (AbstractInsnNode insn : accessor.instructions) {
			if (insn.getOpcode() >= 0) code.add(insn);
		}
		return code.size() == 3 && code.get(0) instanceof VarInsnNode load && load.var == 0
				&& code.get(1) instanceof FieldInsnNode read && read.getOpcode() == Opcodes.GETFIELD && read.owner.equals(members.patched.name)
				&& read.name.equals(field.name) && code.get(2).getOpcode() == Type.getType(field.desc).getOpcode(Opcodes.IRETURN);
	}

	/**
	 * The value the platform gives the component when an object is made the way vanilla makes it: through the constructor
	 * the patch writes with vanilla's parameters, or else what every constructor handing over to the new canonical one
	 * passes, if that is the field's default.
	 */
	private First first(String name, FieldNode field) {
		ClassNode patched = members.patched;
		String canonical = Constructors.canonical(patched);
		String vanillas = Constructors.canonical(members.vanilla);
		int index = 0;
		for (RecordComponentNode component : patched.recordComponents) {
			if (component.name.equals(name)) break;
			index++;
		}
		boolean passed = false;
		boolean onlyDefaults = true;
		for (MethodNode method : patched.methods) {
			MethodInsnNode call = method.name.equals("<init>") ? FieldValues.handsOverTo(patched, method) : null;
			if (call == null || !call.desc.equals(canonical)) continue;
			List<AbstractInsnNode> value = Arguments.of(method, call, index);
			boolean isDefault = value != null && value.size() == 1 && FieldValues.isDefault(value);
			passed = true;
			onlyDefaults &= isDefault;
			if (method.desc.equals(vanillas)
					&& members.patch.constructor(Constructors.simpleName(patched.name), Constructors.declared(patched, method.desc)) != null) {
				if (value == null) return First.unknown("it depends on the constructor's parameters or a lambda");
				if (isDefault) return First.of(List.of());
				return verifies(field, value);
			}
		}
		return passed && onlyDefaults ? First.of(List.of())
				: First.unknown("no constructor the patch writes with vanilla's parameters says what it is");
	}

	private First verifies(FieldNode field, List<AbstractInsnNode> value) {
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "value", "()" + field.desc, null, null);
		value.forEach(insn -> method.instructions.add(insn.clone(java.util.Map.of())));
		method.instructions.add(new InsnNode(Type.getType(field.desc).getOpcode(Opcodes.IRETURN)));
		method.maxStack = 2 * value.size();
		String error = members.verify(List.of(method), Set.of());
		return error == null ? First.of(value) : First.unknown("the value would not verify: " + error);
	}
}
