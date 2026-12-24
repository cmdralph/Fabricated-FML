package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.RecordComponentNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Which constructors the platform adds to a class can be put into vanilla's as they are. */
final class Constructors {
	private final ClassMembers members;

	Constructors(ClassMembers members) {
		this.members = members;
	}

	/** Adds the constructor to the class's taken ones, or to what is left out. */
	void add(MethodNode constructor) {
		String key = members.key(constructor.name + constructor.desc);
		if (members.isOurs(key)) return;
		List<MethodNode> code = References.withLambdas(members.patched, constructor);
		Set<String> used = new TreeSet<>();
		Map<String, Set<String>> tables = new TreeMap<>();
		members.collect(code, used, tables);
		MethodNode carried = retargeted(constructor);
		LeftOut refusal = isCompilersCanonical(members.patched, constructor) ? null : refusal(key, constructor, code, used);
		if (refusal == null) {
			List<MethodNode> checked = new ArrayList<>(code);
			checked.set(0, carried);
			String error = members.verify(checked, used);
			if (error != null) refusal = new LeftOut(key, LeftOut.Reason.WOULD_NOT_VERIFY, error);
		}
		if (refusal != null) {
			members.leftOut.add(refusal);
			return;
		}
		members.constructors.put(carried, code.subList(1, code.size()));
		members.carry(code.subList(0, 1), used, tables);
	}

	/** Why a constructor that isn't the compiler's own can't be taken, or null. */
	private LeftOut refusal(String key, MethodNode constructor, List<MethodNode> code, Set<String> used) {
		String source = members.patch.constructor(members.patched.name, declared(members.patched, constructor.desc));
		if (source == null) return new LeftOut(key, LeftOut.Reason.NOT_WHOLLY_ADDED, null);
		LeftOut refusal = members.refusal(key, constructor, code, used);
		if (refusal != null) return refusal;
		String vanillas = vanillaInitialised(constructor, source);
		return vanillas == null ? null : new LeftOut(key, LeftOut.Reason.VANILLA_INITIALISER, vanillas);
	}

	/**
	 * The vanilla field a constructor assigns although its source doesn't: the value comes from the field's declaration,
	 * which the compiler puts into each constructor that calls {@code super(...)}. Null when there is none.
	 */
	private String vanillaInitialised(MethodNode constructor, String source) {
		for (AbstractInsnNode insn : constructor.instructions) {
			if (insn instanceof FieldInsnNode put && put.getOpcode() == Opcodes.PUTFIELD && put.owner.equals(members.patched.name)
					&& members.vanilla.fields.stream()
							.anyMatch(field -> field.name.equals(put.name) && (field.access & Opcodes.ACC_SYNTHETIC) == 0)
					&& members.patch.fieldNames(put.name).stream().noneMatch(name -> assigns(source, name))) {
				return put.name;
			}
		}
		return null;
	}

	private static boolean assigns(String source, String field) {
		String name = Pattern.quote(field);
		return Pattern.compile("(?:(?<![\\w$.])|\\bthis\\s*\\.\\s*)" + name + "(?![\\w$])\\s*(?:(?:[-+*/%|&^]|<<|>>>?)?=(?!=)|\\+\\+|--)")
				.matcher(source).find();
	}

	/**
	 * The constructor with its {@code super(...)} call naming vanilla's superclass, where the platform changes that and the
	 * call is one that superclass has.
	 */
	private MethodNode retargeted(MethodNode constructor) {
		MethodNode copy = new MethodNode(constructor.access, constructor.name, constructor.desc, constructor.signature,
				constructor.exceptions.toArray(String[]::new));
		constructor.accept(copy);
		if (!members.patched.superName.equals(members.vanilla.superName) && !members.replacesSuperclass()) {
			MethodInsnNode call = References.constructorCall(copy);
			if (call != null && call.owner.equals(members.patched.superName)) call.owner = members.vanilla.superName;
		}
		return copy;
	}

	/**
	 * Whether this is a record's canonical constructor with only what the compiler writes: the call to {@code Record} and
	 * each parameter stored in its component. Nobody wrote its code.
	 */
	static boolean isCompilersCanonical(ClassNode owner, MethodNode constructor) {
		if (owner.recordComponents == null || !constructor.desc.equals(canonical(owner))) return false;
		List<AbstractInsnNode> code = new ArrayList<>();
		for (AbstractInsnNode insn : constructor.instructions) {
			if (insn.getOpcode() >= 0) code.add(insn);
		}
		if (code.size() != 3 + 3 * owner.recordComponents.size() || code.get(code.size() - 1).getOpcode() != Opcodes.RETURN
				|| !loads(code.get(0), Opcodes.ALOAD, 0)
				|| !(code.get(1) instanceof MethodInsnNode call && call.owner.equals("java/lang/Record"))) {
			return false;
		}
		int slot = 1;
		int at = 2;
		for (RecordComponentNode component : owner.recordComponents) {
			Type type = Type.getType(component.descriptor);
			if (!loads(code.get(at), Opcodes.ALOAD, 0) || !loads(code.get(at + 1), type.getOpcode(Opcodes.ILOAD), slot)
					|| !(code.get(at + 2) instanceof FieldInsnNode put && put.getOpcode() == Opcodes.PUTFIELD && put.owner.equals(owner.name)
							&& put.name.equals(component.name))) {
				return false;
			}
			slot += type.getSize();
			at += 3;
		}
		return true;
	}

	private static boolean loads(AbstractInsnNode insn, int opcode, int slot) {
		return insn instanceof VarInsnNode load && load.getOpcode() == opcode && load.var == slot;
	}

	/** The descriptor of a record's canonical constructor. */
	static String canonical(ClassNode record) {
		StringBuilder desc = new StringBuilder("(");
		record.recordComponents.forEach(component -> desc.append(component.descriptor));
		return desc.append(")V").toString();
	}

	static String simpleName(String name) {
		return name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('$')) + 1);
	}

	/** A constructor's parameters as its source declares them, without those the compiler adds in front. */
	static Type[] declared(ClassNode owner, String desc) {
		Type[] parameters = Type.getArgumentTypes(desc);
		int added = 0;
		if ((owner.access & Opcodes.ACC_ENUM) != 0) {
			added = 2;
		} else {
			// A class nested in another and not static is handed the outer object.
			for (InnerClassNode inner : owner.innerClasses) {
				if (inner.name.equals(owner.name) && inner.outerName != null && (inner.access & Opcodes.ACC_STATIC) == 0) added = 1;
			}
		}
		return java.util.Arrays.copyOfRange(parameters, Math.min(added, parameters.length), parameters.length);
	}
}
