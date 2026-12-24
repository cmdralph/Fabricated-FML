package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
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
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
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

/** What the platform adds to one vanilla class, and which of it recipes can give vanilla. */
final class ClassMembers {
	final ClassNode vanilla;
	final ClassNode patched;
	final List<MethodNode> methods = new ArrayList<>();
	/** The lambdas the methods make, which go with them. */
	final List<MethodNode> lambdas = new ArrayList<>();
	final List<FieldNode> fields = new ArrayList<>();
	/**
	 * The fields our own code adds, for the class to have before any mixin: Mixin gives a mod's mixin only the fields that are
	 * there when it starts on the class.
	 */
	final List<FieldNode> declared = new ArrayList<>();
	/** The taken constructors, each with the lambdas it makes. */
	final Map<MethodNode, List<MethodNode>> constructors = new LinkedHashMap<>();
	/** The accessors of the taken record components, by component. */
	final Map<String, MethodNode> accessors = new LinkedHashMap<>();
	/** What gives each field its first value in the game's methods, by field name. */
	final Map<String, List<Insertion>> values = new LinkedHashMap<>();
	/** The code of each field's value as a method, with the lambdas it makes. */
	private final Map<String, List<List<MethodNode>>> valueCode = new LinkedHashMap<>();
	/** The anonymous and local classes and switch tables the taken code uses. */
	final Set<String> helpers = new TreeSet<>();
	/**
	 * The fields that are taken without a value, by name, each with the game's methods whose hooks give it one, as
	 * {@code class#name(args)ret}: they have to be the platform's.
	 */
	final Map<String, List<String>> filled = new LinkedHashMap<>();
	/** The fields of each switch table that the taken code reads. */
	final Map<String, Set<String>> switches = new TreeMap<>();
	final List<LeftOut> leftOut = new ArrayList<>();

	final PatchText patch;
	private final Platform platform;
	/** The members our own code adds, as {@code class#member}. */
	private final Set<String> byHand;
	private final CopiedCode copied;
	private final Map<String, ClassNode> helperNodes = new HashMap<>();

	private ClassNode game;
	private Placement placement;

	/**
	 * A field's value in one of the game's methods.
	 *
	 * @param method     the method, as name and descriptor
	 * @param field      the field's name
	 * @param order      where the value's statement is in the platform's code
	 * @param parameters whether the value may use the method's parameters
	 */
	record Insertion(String method, String field, Placement.Place place, int order, boolean parameters, List<AbstractInsnNode> value) {
		/** The order the values of one method go in. */
		static final Comparator<Insertion> ORDER = Comparator.comparingInt((Insertion one) -> one.place.before())
				.thenComparing(one -> one.place.atTarget())
				// Off the platform's own place, what a declaration gives comes before what a constructor sets over it.
				.thenComparingInt(one -> !one.place.aligned() && one.parameters ? 1 : 0)
				.thenComparingInt(Insertion::order);
	}

	private ClassMembers(Platform platform, ClassNode vanilla, ClassNode patched, Set<String> byHand) throws IOException {
		this.platform = platform;
		this.byHand = byHand;
		this.vanilla = vanilla;
		this.patched = patched;
		this.copied = new CopiedCode(platform.nest(vanilla.name));
		this.patch = platform.patch(vanilla.name);
	}

	/** Null when the platform adds nothing to the class that this is about. */
	static ClassMembers of(Platform platform, String name, Set<String> byHand) throws IOException {
		ClassNode vanilla = NestedClasses.node(platform.vanilla.get(name + ".class"), ClassReader.SKIP_CODE);
		ClassNode patched = NestedClasses.node(platform.patched.get(name + ".class"), ClassReader.EXPAND_FRAMES);
		Set<String> present = new HashSet<>();
		vanilla.methods.forEach(method -> present.add(method.name + method.desc));
		// Where the game only declares a method, the platform's body is added like a method.
		vanilla.methods.stream().filter(method -> (method.access & Opcodes.ACC_ABSTRACT) != 0).map(method -> method.name + method.desc)
				.filter(key -> patched.methods.stream().anyMatch(own -> key.equals(own.name + own.desc) && (own.access & Opcodes.ACC_ABSTRACT) == 0))
				.forEach(present::remove);
		vanilla.fields.forEach(field -> present.add(field.name + ":" + field.desc));
		List<String> components = RecordComponents.added(vanilla, patched);
		// A component's accessor goes with its field; the bridge to it is a bridge like any other.
		List<MethodNode> addedMethods = patched.methods.stream().filter(method -> !present.contains(method.name + method.desc)
				&& !method.name.equals("<clinit>")
				&& !(components.contains(method.name) && method.desc.startsWith("()") && (method.access & Opcodes.ACC_SYNTHETIC) == 0)).toList();
		List<FieldNode> addedFields = patched.fields.stream().filter(field -> (field.access & Opcodes.ACC_SYNTHETIC) == 0
				&& !present.contains(field.name + ":" + field.desc) && !components.contains(field.name)).toList();
		if (addedMethods.isEmpty() && addedFields.isEmpty() && components.isEmpty() && !platform.shapes.constructors().containsKey(name)) return null;
		ClassMembers members = new ClassMembers(platform, vanilla, patched, byHand);
		Map<Boolean, List<FieldNode>> constant = addedFields.stream().collect(Collectors.partitioningBy(field -> EnumConstants.is(field)
				&& !byHand.contains(members.key(field.name + ":" + field.desc))));
		members.constants(constant.get(true));
		constant.get(false).forEach(members::field);
		components.forEach(new RecordComponents(members)::add);
		Constructors constructors = new Constructors(members);
		for (MethodNode method : addedMethods) {
			if (method.name.equals("<init>")) constructors.add(method);
			else if ((method.access & Opcodes.ACC_SYNTHETIC) == 0) members.method(method);
		}
		addedMethods.stream().filter(method -> (method.access & Opcodes.ACC_BRIDGE) != 0).forEach(bridge -> members.bridge(bridge, present));
		members.captured(present);
		return members;
	}

	/**
	 * The variables of an enclosing method, and the enclosing object, that the platform's nested class keeps and the game's
	 * doesn't, where taken code reads them: fields the compiler made, which only a constructor fills.
	 */
	private void captured(Set<String> present) {
		Set<String> read = new HashSet<>();
		Stream.concat(Stream.concat(methods.stream(), lambdas.stream()), constructors.values().stream().flatMap(List::stream))
				.flatMap(code -> References.of(code).stream()).filter(reference -> vanilla.name.equals(reference.owner()))
				.forEach(reference -> read.add(reference.name() + ":" + reference.desc()));
		for (FieldNode field : patched.fields) {
			String member = field.name + ":" + field.desc;
			if ((field.access & Opcodes.ACC_SYNTHETIC) == 0 || present.contains(member) || !read.contains(member)) continue;
			String obstacle = fill(field);
			if (obstacle != null) leave(key(member), LeftOut.Reason.NEEDS_INITIALISER, obstacle);
		}
	}

	/**
	 * Takes a field without a value, which the hooks of the game's methods that set it give it; or says why those can't.
	 */
	String fill(FieldNode field) {
		if (byHand.contains(key(field.name + ":" + field.desc))) {
			if (!isInterface() && !declared.contains(field)) declared.add(field);
			return "our own code adds it";
		}
		Filling filling = Filling.of(platform, game(), patched, field);
		if (filling.obstacle() != null) return filling.obstacle();
		for (String method : filling.methods()) {
			if (platform.kept(method)) return "a rule keeps " + method + " the game's";
		}
		if (!fields.contains(field)) fields.add(field);
		if (!filling.methods().isEmpty()) filled.put(field.name, filling.methods());
		return null;
	}

	/** The taken constants of an enum. */
	List<FieldNode> constants() {
		return fields.stream().filter(EnumConstants::is).toList();
	}

	/** Whether there is anything to give the game's class. */
	boolean adds() {
		return !methods.isEmpty() || !fields.isEmpty() || !constructors.isEmpty() || !declared.isEmpty();
	}

	/** The game's class with its code, as recipes are written over it. */
	ClassNode game() {
		if (game == null) game = NestedClasses.node(platform.vanilla.get(vanilla.name + ".class"), ClassReader.EXPAND_FRAMES);
		return game;
	}

	/** One of the game's methods, or null when the class doesn't have it. */
	MethodNode gameMethod(String key) {
		return game().methods.stream().filter(method -> (method.name + method.desc).equals(key)).findFirst().orElse(null);
	}

	/**
	 * Takes back a field's value. The field stays where hooks can give it one, and goes with it otherwise, as does the
	 * accessor of a record component. A constant of an enum goes with all others.
	 */
	void drop(String name, String why) {
		FieldNode field = fields.stream().filter(candidate -> candidate.name.equals(name)).findFirst().orElseThrow();
		if (EnumConstants.is(field)) {
			leaveConstants(constants(), name + ": " + why);
			return;
		}
		values.remove(name);
		valueCode.remove(name);
		recount();
		String obstacle = fill(field);
		if (obstacle == null) return;
		fields.remove(field);
		why += "; " + obstacle;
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
	void recount() {
		lambdas.clear();
		helpers.clear();
		switches.clear();
		List<List<MethodNode>> all = new ArrayList<>();
		methods.forEach(method -> all.add(References.withLambdas(patched, method)));
		constructors.forEach((constructor, made) -> {
			List<MethodNode> code = new ArrayList<>(List.of(constructor));
			code.addAll(made);
			all.add(code);
		});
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

	/** Whether the class gets a new superclass whose constructors take other arguments than the old one's. */
	boolean replacesSuperclass() {
		return platform.shapes.constructors().containsKey(vanilla.name);
	}

	private boolean isInterface() {
		return (vanilla.access & Opcodes.ACC_INTERFACE) != 0;
	}

	/** Whether our own code adds the member, which is then left out whether or not it could be taken. */
	boolean isOurs(String key) {
		if (!byHand.contains(key)) return false;
		leave(key, LeftOut.Reason.BY_HAND, null);
		return true;
	}

	private void field(FieldNode field) {
		if (isOurs(key(field.name + ":" + field.desc))) {
			fill(field);
			return;
		}
		LeftOut unvalued = unvalued(field);
		if (unvalued == null) {
			fields.add(field);
			return;
		}
		String obstacle = fill(field);
		if (obstacle == null) return;
		leave(unvalued.key(), unvalued.reason(), unvalued.detail() == null ? obstacle : unvalued.detail() + "; " + obstacle);
	}

	/** Takes the constants the platform adds to the enum: all of them or none, as one method lists them. */
	private void constants(List<FieldNode> added) {
		if (added.isEmpty()) return;
		String obstacle = EnumConstants.obstacle(game(), patched);
		for (FieldNode field : added) {
			if (obstacle != null) break;
			List<FieldValues.Use> made = FieldValues.of(game(), patched, field, true).uses();
			LeftOut refusal = made.isEmpty() ? new LeftOut(field.name, LeftOut.Reason.NEEDS_INITIALISER, null) : value(field.name, field, made);
			if (refusal == null) fields.add(field);
			else obstacle = field.name + ": " + (refusal.detail() == null ? refusal.reason().text : refusal.detail());
		}
		if (obstacle != null) leaveConstants(added, obstacle);
	}

	private void leaveConstants(List<FieldNode> constants, String why) {
		for (FieldNode field : constants) {
			values.remove(field.name);
			valueCode.remove(field.name);
			fields.remove(field);
			leave(key(field.name + ":" + field.desc), LeftOut.Reason.ENUM_CONSTANT, why);
		}
		recount();
	}

	/** Takes what gives a field its value in the game's methods, or says why that can't be put there by itself. */
	private LeftOut unvalued(FieldNode field) {
		String key = key(field.name + ":" + field.desc);
		if (isInterface()) return new LeftOut(key, LeftOut.Reason.INTERFACE_FIELD, null);
		if (vanilla.fields.stream().anyMatch(other -> other.name.equals(field.name))) return new LeftOut(key, LeftOut.Reason.RETYPED_FIELD, null);
		if (!patch.writesField(field.name)) return new LeftOut(key, LeftOut.Reason.NOT_WHOLLY_ADDED, null);
		FieldValues value = FieldValues.of(game(), patched, field, patch.declaresValue(field.name));
		if (!value.simple() || !value.uses().isEmpty() && !patch.assigns(field.name)) {
			return new LeftOut(key, LeftOut.Reason.NEEDS_INITIALISER, null);
		}
		return value(key, field, value.uses());
	}

	/** Takes what gives a field its value in the game's methods, or says why not. */
	private LeftOut value(String key, FieldNode field, List<FieldValues.Use> uses) {
		List<List<MethodNode>> all = new ArrayList<>();
		List<Insertion> insertions = new ArrayList<>();
		for (FieldValues.Use use : uses) {
			String desc = use.parameters() ? use.method().substring(use.method().indexOf('(')) : "()V";
			List<MethodNode> code = References.withLambdas(patched, setter(field, desc, use.value()));
			Set<String> used = new TreeSet<>();
			collect(code, used, new TreeMap<>());
			LeftOut refusal = refusal(key, code.get(0), code, used);
			String error = refusal == null ? verify(code, used) : null;
			if (error != null) refusal = new LeftOut(key, LeftOut.Reason.WOULD_NOT_VERIFY, error);
			if (refusal != null) return refusal;
			Placement.Result placed = place(use);
			if (placed.place() == null) return new LeftOut(key, LeftOut.Reason.NEEDS_INITIALISER, placed.why());
			int order = use.source().instructions.indexOf(use.put());
			insertions.add(new Insertion(use.method(), field.name, placed.place(), order, use.parameters(), use.value()));
			all.add(code);
		}
		initialise(field.name, insertions, all);
		return null;
	}

	/** Where a value goes in the game's method, or why it can go nowhere. */
	Placement.Result place(FieldValues.Use use) {
		if (placement == null) placement = new Placement(game(), patched, platform.kind.namedVariables());
		return placement.place(gameMethod(use.method()), use);
	}

	/** Records what gives a field its value, with that code as methods and what they bring along. */
	void initialise(String field, List<Insertion> insertions, List<List<MethodNode>> code) {
		if (insertions.isEmpty()) return;
		values.put(field, insertions);
		valueCode.put(field, code);
		recount();
	}

	/** A method that does nothing but give a field its value. */
	MethodNode setter(FieldNode field, String desc, List<AbstractInsnNode> value) {
		boolean isStatic = (field.access & Opcodes.ACC_STATIC) != 0;
		MethodNode setter = new MethodNode(isStatic ? Opcodes.ACC_STATIC : 0, "ffml$" + field.name, desc, null, null);
		if (!isStatic) setter.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
		value.forEach(insn -> setter.instructions.add(insn.clone(Map.of())));
		setter.instructions.add(new FieldInsnNode(isStatic ? Opcodes.PUTSTATIC : Opcodes.PUTFIELD, vanilla.name, field.name, field.desc));
		setter.instructions.add(new InsnNode(Opcodes.RETURN));
		setter.maxStack = stack(value.size());
		setter.maxLocals = Type.getArgumentsAndReturnSizes(desc) >> 2;
		return setter;
	}

	/** A bound on the stack that values need: two slots for every instruction of the longest. */
	static int stack(int instructions) {
		return 2 + 2 * instructions;
	}

	/** The code that gives a field its value, once for each of the game's methods that does. */
	List<List<MethodNode>> valueCode(String field) {
		return valueCode.getOrDefault(field, List.of());
	}

	/**
	 * The field of the platform's whose value a field's value reads in a method that only sets it later, or null. The value
	 * would find it unset, which the platform's code doesn't.
	 */
	String readTooEarly(String field) {
		for (Insertion insertion : values.getOrDefault(field, List.of())) {
			for (AbstractInsnNode insn : insertion.value) {
				if (!(insn instanceof FieldInsnNode read) || !read.owner.equals(vanilla.name) || read.name.equals(field)
						|| read.getOpcode() != Opcodes.GETFIELD && read.getOpcode() != Opcodes.GETSTATIC) {
					continue;
				}
				List<Insertion> there = values.getOrDefault(read.name, List.of()).stream()
						.filter(other -> other.method.equals(insertion.method)).toList();
				if (!there.isEmpty() && there.stream().noneMatch(other -> Insertion.ORDER.compare(other, insertion) < 0)) return read.name;
			}
		}
		return null;
	}

	private void leave(String key, LeftOut.Reason reason, String detail) {
		leftOut.add(new LeftOut(key, reason, detail));
	}

	private void method(MethodNode method) {
		String key = key(method.name + method.desc);
		if (isOurs(key)) return;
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

	/** Records the lambdas a method makes and the classes it uses, which go with it. */
	void carry(List<MethodNode> code, Set<String> used, Map<String, Set<String>> tables) {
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
		ClassNode as = patched();
		as.interfaces = platform.interfaces(vanilla);
		for (MethodNode method : code) {
			// A copy: the new superclass goes into a constructor's call of the old one's.
			MethodNode copy = new MethodNode(method.access, method.name, method.desc, null, null);
			method.accept(copy);
			as.methods.add(copy);
		}
		platform.shapes.table().apply(as);
		String error = game.check(as);
		for (String name : used) {
			if (error != null || NestedClasses.isSwitchMap(helper(name))) continue;
			ClassWriter writer = new ClassWriter(0);
			helper(name).accept(writer);
			error = game.check(writer.toByteArray());
		}
		return error;
	}

	/** The class as vanilla declares it, at the platform's class file version and without methods. */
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
}
