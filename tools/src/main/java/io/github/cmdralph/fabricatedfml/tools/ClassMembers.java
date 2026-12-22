package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** What the platform adds to one vanilla class, and which of it a mixin can give vanilla. */
final class ClassMembers {
	final ClassNode vanilla;
	final ClassNode patched;
	final List<MethodNode> methods = new ArrayList<>();
	/** The lambdas the methods make, which go with them. */
	final List<MethodNode> lambdas = new ArrayList<>();
	final List<FieldNode> fields = new ArrayList<>();
	/** The taken constructors, each with the lambdas it makes. */
	final Map<MethodNode, List<MethodNode>> constructors = new LinkedHashMap<>();
	/** The accessors of the taken record components, by component. */
	final Map<String, MethodNode> accessors = new LinkedHashMap<>();
	/** The instructions that give a field its first value, by field name; static fields apart. */
	final Map<String, List<AbstractInsnNode>> values = new LinkedHashMap<>();
	final Map<String, List<AbstractInsnNode>> staticValues = new LinkedHashMap<>();
	/** The values set when a constructor of vanilla's is done, by its descriptor and in the order it sets them. */
	final Map<String, Map<Integer, Assigned>> afterwards = new TreeMap<>();
	/** The code of each field's value as a method, with the lambdas it makes. */
	private final Map<String, List<List<MethodNode>>> valueCode = new LinkedHashMap<>();
	/** The anonymous and local classes and switch tables the taken code uses. */
	final Set<String> helpers = new TreeSet<>();
	/** The fields of each switch table that the taken code reads. */
	final Map<String, Set<String>> switches = new TreeMap<>();
	final List<LeftOut> leftOut = new ArrayList<>();

	final PatchText patch;
	private final Platform platform;
	private final CopiedCode copied;
	private final Map<String, ClassNode> helperNodes = new HashMap<>();

	/** A field and the instructions that compute its value. */
	record Assigned(FieldNode field, List<AbstractInsnNode> value) {
	}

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
		List<String> components = RecordComponents.added(vanilla, patched);
		// A component's accessor goes with its field; the bridge to it is a bridge like any other.
		List<MethodNode> addedMethods = patched.methods.stream().filter(method -> !present.contains(method.name + method.desc)
				&& !method.name.equals("<clinit>")
				&& !(components.contains(method.name) && method.desc.startsWith("()") && (method.access & Opcodes.ACC_SYNTHETIC) == 0)).toList();
		List<FieldNode> addedFields = patched.fields.stream().filter(field -> (field.access & Opcodes.ACC_SYNTHETIC) == 0
				&& !present.contains(field.name + ":" + field.desc) && !components.contains(field.name)).toList();
		if (addedMethods.isEmpty() && addedFields.isEmpty() && components.isEmpty()) return null;
		ClassMembers members = new ClassMembers(platform, vanilla, patched);
		addedFields.forEach(members::field);
		components.forEach(new RecordComponents(members)::add);
		Constructors constructors = new Constructors(members);
		for (MethodNode method : addedMethods) {
			if (method.name.equals("<init>")) constructors.add(method);
			else if ((method.access & Opcodes.ACC_SYNTHETIC) == 0) members.method(method);
		}
		addedMethods.stream().filter(method -> (method.access & Opcodes.ACC_BRIDGE) != 0).forEach(bridge -> members.bridge(bridge, present));
		return members;
	}

	/** Whether there is anything for a mixin to carry. */
	boolean needsMixin() {
		return !methods.isEmpty() || !fields.isEmpty();
	}

	/** Takes back a field, and the accessor of a record component with it. */
	void drop(String name, String why) {
		FieldNode field = fields.stream().filter(candidate -> candidate.name.equals(name)).findFirst().orElseThrow();
		fields.remove(field);
		values.remove(name);
		staticValues.remove(name);
		afterwards.values().forEach(assigned -> assigned.values().removeIf(entry -> entry.field().name.equals(name)));
		afterwards.values().removeIf(Map::isEmpty);
		valueCode.remove(name);
		recount();
		leave(key(name + ":" + field.desc), LeftOut.Reason.NEEDS_INITIALISER, why);
		MethodNode accessor = accessors.remove(name);
		if (accessor != null) {
			methods.remove(accessor);
			leave(key(name + accessor.desc), LeftOut.Reason.NEEDS_INITIALISER, why);
		}
	}

	/** Takes back a method, with its bridges and what only it used. */
	void drop(MethodNode method, LeftOut.Reason reason, String detail) {
		methods.remove(method);
		methods.removeIf(bridge -> (bridge.access & Opcodes.ACC_BRIDGE) != 0 && References.of(bridge).stream().anyMatch(reference ->
				method.name.equals(reference.name()) && method.desc.equals(reference.desc()) && vanilla.name.equals(reference.owner())));
		leave(key(method.name + method.desc), reason, detail);
		recount();
	}

	/** Works out again which lambdas and classes go along. */
	private void recount() {
		lambdas.clear();
		helpers.clear();
		switches.clear();
		List<List<MethodNode>> all = new ArrayList<>();
		methods.forEach(method -> all.add(References.withLambdas(patched, method)));
		valueCode.values().forEach(all::addAll);
		for (List<MethodNode> code : all) {
			Set<String> used = new TreeSet<>();
			Map<String, Set<String>> tables = new TreeMap<>();
			collect(code, used, tables);
			carry(code, used, tables);
		}
	}

	ClassNode helper(String name) {
		return helperNodes.computeIfAbsent(name, key -> NestedClasses.node(platform.patched.get(key + ".class"), 0));
	}

	String key(String member) {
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
			ClassNode code = NestedClasses.node(platform.vanilla.get(vanilla.name + ".class"), 0);
			FieldValues value = FieldValues.of(code, patched, field, patch.declaresValue(field.name));
			boolean isDefault = value.value().isEmpty() && value.afterwards().isEmpty();
			if (!value.simple() || !isDefault && !patch.assigns(field.name)) leave(key, LeftOut.Reason.NEEDS_INITIALISER, null);
			else if (value(key, field, value)) fields.add(field);
		}
	}

	/** Takes what gives a field its value, or says why not. */
	private boolean value(String key, FieldNode field, FieldValues value) {
		List<List<MethodNode>> all = new ArrayList<>();
		if (!value.value().isEmpty()) all.add(References.withLambdas(patched, setter(field, "()V", value.value())));
		value.afterwards().forEach((desc, placed) -> all.add(References.withLambdas(patched, setter(field, desc, placed.value()))));
		for (List<MethodNode> code : all) {
			Set<String> used = new TreeSet<>();
			collect(code, used, new TreeMap<>());
			LeftOut refusal = refusal(key, code.get(0), code, used);
			String error = refusal == null ? verify(code, used) : null;
			if (error != null) refusal = new LeftOut(key, LeftOut.Reason.WOULD_NOT_VERIFY, error);
			if (refusal != null) {
				leftOut.add(refusal);
				return false;
			}
		}
		if (!value.value().isEmpty()) ((field.access & Opcodes.ACC_STATIC) != 0 ? staticValues : values).put(field.name, value.value());
		value.afterwards().forEach((desc, placed) ->
				afterwards.computeIfAbsent(desc, ignored -> new TreeMap<>()).put(placed.place(), new Assigned(field, placed.value())));
		if (!all.isEmpty()) valueCode.put(field.name, all);
		recount();
		return true;
	}

	/** A method that does nothing but give a field its value. */
	MethodNode setter(FieldNode field, String desc, List<AbstractInsnNode> value) {
		boolean isStatic = (field.access & Opcodes.ACC_STATIC) != 0;
		MethodNode setter = new MethodNode(isStatic ? Opcodes.ACC_STATIC : 0, "ffml$" + field.name, desc, null, null);
		if (!isStatic) setter.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
		value.forEach(insn -> setter.instructions.add(insn.clone(Map.of())));
		setter.instructions.add(new FieldInsnNode(isStatic ? Opcodes.PUTSTATIC : Opcodes.PUTFIELD, vanilla.name, field.name, field.desc));
		setter.instructions.add(new InsnNode(Opcodes.RETURN));
		setter.maxStack = MixinWriter.stack(value.size());
		setter.maxLocals = Type.getArgumentsAndReturnSizes(desc) >> 2;
		return setter;
	}

	/** The code that gives a field its value, once for each constructor that has its own. */
	List<List<MethodNode>> valueCode(String field) {
		List<List<MethodNode>> code = valueCode.get(field);
		if (code != null) return code;
		List<AbstractInsnNode> value = values.get(field);
		return value == null ? List.of()
				: List.of(List.of(setter(fields.stream().filter(candidate -> candidate.name.equals(field)).findFirst().orElseThrow(), "()V", value)));
	}

	private void leave(String key, LeftOut.Reason reason, String detail) {
		leftOut.add(new LeftOut(key, reason, detail));
	}

	private void method(MethodNode method) {
		String key = key(method.name + method.desc);
		if ((method.access & Opcodes.ACC_ABSTRACT) != 0 && (vanilla.access & Opcodes.ACC_ABSTRACT) == 0) {
			leave(key, LeftOut.Reason.ABSTRACT_IN_CONCRETE_CLASS, null);
			return;
		}
		if (!patch.writesMethod(method.name, method.desc)) {
			leave(key, LeftOut.Reason.NOT_WHOLLY_ADDED, null);
			return;
		}
		List<MethodNode> code = References.withLambdas(patched, method);
		Set<String> used = new TreeSet<>();
		Map<String, Set<String>> tables = new TreeMap<>();
		collect(code, used, tables);
		LeftOut refusal = refusal(key, method, code, used);
		if (refusal == null) refusal = overriding(key, method);
		if (refusal == null) {
			String error = verify(code, used);
			if (error != null) refusal = new LeftOut(key, LeftOut.Reason.WOULD_NOT_VERIFY, error);
		}
		if (refusal == null) take(method, code, used, tables);
		else leftOut.add(refusal);
	}

	/** What rules out any code the patch wrote, method or constructor; null when nothing does. */
	LeftOut refusal(String key, MethodNode method, List<MethodNode> code, Set<String> used) {
		String copy = copied.find(patched, method);
		for (String name : used) {
			for (MethodNode other : helper(name).methods) {
				if (copy == null && !NestedClasses.isSwitchMap(helper(name))) copy = copied.find(helper(name), other);
			}
		}
		if (copy != null) return new LeftOut(key, LeftOut.Reason.VANILLA_CODE, copy);
		if (code.stream().flatMap(body -> References.of(body).stream()).anyMatch(reference -> "$assertionsDisabled".equals(reference.name())
				&& reference.owner().equals(vanilla.name) && vanilla.fields.stream().noneMatch(field -> field.name.equals(reference.name())))) {
			return new LeftOut(key, LeftOut.Reason.ASSERTION, null);
		}
		return code.stream().anyMatch(ClassMembers::serializable) ? new LeftOut(key, LeftOut.Reason.SERIALIZABLE_LAMBDA, null) : null;
	}

	/** Adds a method that passed, with its lambdas and the classes it uses. */
	void take(MethodNode method, List<MethodNode> code, Set<String> used, Map<String, Set<String>> tables) {
		methods.add(method);
		carry(code, used, tables);
	}

	private void carry(List<MethodNode> code, Set<String> used, Map<String, Set<String>> tables) {
		for (MethodNode lambda : code.subList(1, code.size())) {
			if (!lambdas.contains(lambda)) lambdas.add(lambda);
		}
		helpers.addAll(used);
		tables.forEach((table, names) -> switches.computeIfAbsent(table, ignored -> new TreeSet<>()).addAll(names));
	}

	/** The anonymous and local classes and switch tables that code uses, and that those use in turn. */
	void collect(List<MethodNode> code, Set<String> used, Map<String, Set<String>> tables) {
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

	/** Refuses to replace what a class above has: a method the game calls would change what the game does, mod or no mod. */
	private LeftOut overriding(String key, MethodNode method) {
		if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0) return null;
		Set<String> above = new LinkedHashSet<>();
		Deque<String> waiting = new ArrayDeque<>(platform.tweaked.supertypes(vanilla.name));
		while (!waiting.isEmpty()) {
			String name = waiting.remove();
			List<String> further = above.add(name) ? platform.tweaked.supertypes(name) : null;
			if (further != null) waiting.addAll(further);
		}
		for (String name : above) {
			ClassIndex.ClassInfo info = platform.tweaked.get(name);
			Integer access = info == null ? null : info.methodAccess(method.name + method.desc);
			if (access == null || (access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0) continue;
			if ((access & Opcodes.ACC_FINAL) != 0) return new LeftOut(key, LeftOut.Reason.FINAL_IN_SUPERCLASS, name);
			if (platform.vanilla.containsKey(name + ".class")) return new LeftOut(key, LeftOut.Reason.OVERRIDES_VANILLA, name);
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

	String verify(List<MethodNode> code, Set<String> used) {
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
		// The verifier wants a field stored before super(...) declared, as an inner class's outer object is.
		as.fields.addAll(patched.fields);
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
