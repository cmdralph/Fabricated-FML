package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** What the platform adds to one vanilla class, and which of it a mixin can give vanilla. */
final class ClassMembers {
	final ClassNode vanilla;
	final ClassNode patched;
	final List<MethodNode> methods = new ArrayList<>();
	/** The lambdas the methods make, which go with them. */
	final List<MethodNode> lambdas = new ArrayList<>();
	final List<FieldNode> fields = new ArrayList<>();
	/** The instructions that give a field its first value, by field name; static fields apart. */
	final Map<String, List<AbstractInsnNode>> values = new LinkedHashMap<>();
	final Map<String, List<AbstractInsnNode>> staticValues = new LinkedHashMap<>();
	/** The anonymous and local classes and switch tables the taken code uses. */
	final Set<String> helpers = new TreeSet<>();
	/** The fields of each switch table that the taken code reads. */
	final Map<String, Set<String>> switches = new TreeMap<>();
	final List<LeftOut> leftOut = new ArrayList<>();

	private final Platform platform;
	private final CopiedCode copied;
	private final PatchText patch;
	private final Map<String, ClassNode> helperNodes = new HashMap<>();

	private ClassMembers(Platform platform, ClassNode vanilla, ClassNode patched) throws IOException {
		this.platform = platform;
		this.vanilla = vanilla;
		this.patched = patched;
		this.copied = new CopiedCode(platform.nest(vanilla.name));
		this.patch = platform.patch(vanilla.name);
	}

	/** Null when the platform adds no member to the class. */
	static ClassMembers of(Platform platform, String name) throws IOException {
		ClassNode vanilla = NestedClasses.node(platform.vanilla.get(name + ".class"), ClassReader.SKIP_CODE);
		ClassNode patched = NestedClasses.node(platform.patched.get(name + ".class"), 0);
		Set<String> present = new HashSet<>();
		vanilla.methods.forEach(method -> present.add(method.name + method.desc));
		vanilla.fields.forEach(field -> present.add(field.name + ":" + field.desc));
		List<MethodNode> addedMethods = patched.methods.stream()
				.filter(method -> !present.contains(method.name + method.desc) && !method.name.equals("<clinit>")).toList();
		List<FieldNode> addedFields = patched.fields.stream()
				.filter(field -> (field.access & Opcodes.ACC_SYNTHETIC) == 0 && !present.contains(field.name + ":" + field.desc)).toList();
		if (addedMethods.isEmpty() && addedFields.isEmpty()) return null;
		ClassMembers members = new ClassMembers(platform, vanilla, patched);
		addedFields.forEach(members::field);
		addedMethods.stream().filter(method -> (method.access & Opcodes.ACC_SYNTHETIC) == 0).forEach(members::method);
		addedMethods.stream().filter(method -> (method.access & Opcodes.ACC_BRIDGE) != 0).forEach(bridge -> members.bridge(bridge, present));
		return members;
	}

	boolean isEmpty() {
		return methods.isEmpty() && fields.isEmpty();
	}

	ClassNode helper(String name) {
		return helperNodes.computeIfAbsent(name, key -> NestedClasses.node(platform.patched.get(key + ".class"), 0));
	}

	private String key(String member) {
		return vanilla.name + "#" + member;
	}

	private boolean isInterface() {
		return (vanilla.access & Opcodes.ACC_INTERFACE) != 0;
	}

	private void field(FieldNode field) {
		String key = key(field.name + ":" + field.desc);
		if ((field.access & Opcodes.ACC_ENUM) != 0) leave(key, LeftOut.Reason.ENUM_CONSTANT, null);
		else if (isInterface()) leave(key, LeftOut.Reason.INTERFACE_FIELD, null);
		else if (vanilla.fields.stream().anyMatch(other -> other.name.equals(field.name))) leave(key, LeftOut.Reason.RETYPED_FIELD, null);
		else if (!patch.writesField(field.name)) leave(key, LeftOut.Reason.NOT_WHOLLY_ADDED, null);
		else {
			Set<String> constructors = new HashSet<>();
			for (MethodNode method : vanilla.methods) {
				if (method.name.equals("<init>")) constructors.add(method.desc);
			}
			FieldValues value = FieldValues.of(patched, field, constructors);
			if (!value.simple() || !value.value().isEmpty() && !patch.assigns(field.name)) {
				leave(key, LeftOut.Reason.NEEDS_INITIALISER, null);
				return;
			}
			fields.add(field);
			if (!value.value().isEmpty()) ((field.access & Opcodes.ACC_STATIC) != 0 ? staticValues : values).put(field.name, value.value());
		}
	}

	private void leave(String key, LeftOut.Reason reason, String detail) {
		leftOut.add(new LeftOut(key, reason, detail));
	}

	private void method(MethodNode method) {
		String key = key(method.name + method.desc);
		if (method.name.equals("<init>")) {
			leave(key, LeftOut.Reason.CONSTRUCTOR, null);
		} else if ((method.access & Opcodes.ACC_ABSTRACT) != 0 && (vanilla.access & Opcodes.ACC_ABSTRACT) == 0) {
			leave(key, LeftOut.Reason.ABSTRACT_IN_CONCRETE_CLASS, null);
		} else if (!patch.writesMethod(method.name, method.desc)) {
			leave(key, LeftOut.Reason.NOT_WHOLLY_ADDED, null);
		} else {
			take(key, method);
		}
	}

	/** Takes a method the patch wrote, with what it needs, unless something in it rules it out. */
	private void take(String key, MethodNode method) {
		List<MethodNode> code = References.withLambdas(patched, method);
		Set<String> used = new TreeSet<>();
		Map<String, Set<String>> tables = new TreeMap<>();
		collect(code, used, tables);
		String copy = copied.find(patched, method);
		for (String name : used) {
			for (MethodNode other : helper(name).methods) {
				if (copy == null && !NestedClasses.isSwitchMap(helper(name))) copy = copied.find(helper(name), other);
			}
		}
		if (copy != null) {
			leave(key, LeftOut.Reason.VANILLA_CODE, copy);
			return;
		}
		String overridden = finalInSuperclass(method);
		if (overridden != null) {
			leave(key, LeftOut.Reason.FINAL_IN_SUPERCLASS, overridden);
			return;
		}
		if (code.stream().flatMap(body -> References.of(body).stream()).anyMatch(reference -> "$assertionsDisabled".equals(reference.name())
				&& reference.owner().equals(vanilla.name) && vanilla.fields.stream().noneMatch(field -> field.name.equals(reference.name())))) {
			leave(key, LeftOut.Reason.ASSERTION, null);
			return;
		}
		if (code.stream().anyMatch(ClassMembers::serializable)) {
			leave(key, LeftOut.Reason.SERIALIZABLE_LAMBDA, null);
			return;
		}
		String error = verify(code, used);
		if (error != null) {
			leave(key, LeftOut.Reason.WOULD_NOT_VERIFY, error);
			return;
		}
		methods.add(method);
		for (MethodNode lambda : code.subList(1, code.size())) {
			if (!lambdas.contains(lambda)) lambdas.add(lambda);
		}
		helpers.addAll(used);
		tables.forEach((table, names) -> switches.computeIfAbsent(table, ignored -> new TreeSet<>()).addAll(names));
	}

	/** The anonymous and local classes and switch tables that code uses, and that those use in turn. */
	private void collect(List<MethodNode> code, Set<String> used, Map<String, Set<String>> tables) {
		for (MethodNode method : code) {
			for (References.Reference reference : References.of(method)) {
				String name = reference.owner();
				// The class itself and those around it are vanilla's to begin with.
				if (!NestedClasses.isNumbered(name) || vanilla.name.equals(name) || vanilla.name.startsWith(name + "$")
						|| !platform.patched.containsKey(name + ".class")) {
					continue;
				}
				boolean table = NestedClasses.isSwitchMap(helper(name));
				// Vanilla's own anonymous class is its code, and there already.
				if (!table && platform.vanilla.containsKey(name + ".class")) continue;
				if (table && reference.name() != null) tables.computeIfAbsent(name, ignored -> new TreeSet<>()).add(reference.name());
				if (used.add(name) && !table) collect(helper(name).methods, used, tables);
			}
		}
	}

	private String finalInSuperclass(MethodNode method) {
		if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0) return null;
		for (String name = vanilla.superName; name != null; ) {
			ClassIndex.ClassInfo info = platform.tweaked.get(name);
			if (info == null) return null;
			Integer access = info.methodAccess(method.name + method.desc);
			if (access != null && (access & Opcodes.ACC_FINAL) != 0 && (access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0) return name;
			name = info.superName();
		}
		return null;
	}

	private static boolean serializable(MethodNode method) {
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof InvokeDynamicInsnNode dynamic && dynamic.bsm.getName().equals("altMetafactory")
					&& dynamic.bsmArgs.length > 3 && dynamic.bsmArgs[3] instanceof Integer flags && (flags & 1) != 0) {
				return true;
			}
		}
		return false;
	}

	private String verify(List<MethodNode> code, Set<String> used) {
		Verification game = platform.onServer(vanilla.name) ? platform.server : platform.client;
		String error = game.check(patched(), platform.interfaces(vanilla), code);
		for (String name : used) {
			if (error != null || NestedClasses.isSwitchMap(helper(name))) continue;
			ClassWriter writer = new ClassWriter(0);
			helper(name).accept(writer);
			error = game.check(writer.toByteArray());
		}
		return error;
	}

	/** The class as vanilla declares it, at the platform's class file version. */
	private ClassNode patched() {
		ClassNode as = new ClassNode();
		as.visit(patched.version, vanilla.access, vanilla.name, null, vanilla.superName, null);
		return as;
	}

	/**
	 * A bridge is the compiler's forwarding method, needed for a generic or covariant call to arrive: taken when it forwards
	 * to a taken method, or when an injected interface calls it.
	 */
	private void bridge(MethodNode bridge, Set<String> present) {
		for (AbstractInsnNode insn : bridge.instructions) {
			if (!(insn instanceof MethodInsnNode call) || !call.name.equals(bridge.name)) continue;
			boolean taken = methods.stream().anyMatch(method -> method.name.equals(call.name) && method.desc.equals(call.desc));
			boolean needed = present.contains(call.name + call.desc) && platform.declaredByInjected(bridge.name + bridge.desc);
			if (!taken && !needed) return;
			String error = verify(List.of(bridge), Set.of());
			if (error == null) methods.add(bridge);
			else leave(key(bridge.name + bridge.desc), LeftOut.Reason.WOULD_NOT_VERIFY, error);
			return;
		}
	}

	/** Whether a handle or call is to one of the lambdas taken with the methods. */
	boolean isLambda(String owner, String name, String desc) {
		return owner.equals(vanilla.name) && lambdas.stream().anyMatch(lambda -> lambda.name.equals(name) && lambda.desc.equals(desc));
	}

	static Handle redirect(Handle handle, String owner) {
		return new Handle(handle.getTag(), owner, handle.getName(), handle.getDesc(), handle.isInterface());
	}
}
