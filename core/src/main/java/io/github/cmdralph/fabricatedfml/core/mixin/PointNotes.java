package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Key;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Kind;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Point;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Variable;

/**
 * Notes what the injectors of mixins into a class pick in its methods, which variables their handlers find there, and which
 * methods the mixins put there.
 */
final class PointNotes {
	private final Map<Key, Point> points;
	private final Budget budget;
	private final ClassIndex world;
	private final String target;
	private final int level;
	private final Map<MethodNode, Map<AbstractInsnNode, Integer>> positions = new IdentityHashMap<>();
	private final Map<String, MixinLocals> locals = new HashMap<>();
	/** The class as Mixin reads it to change it, and as it reads it besides: read where a handler takes variables. */
	private ClassNode expanded;
	private ClassNode written;

	/**
	 * @param world has the class in the form that is looked at
	 * @param level the {@link MixinLevel} by whose rules Mixin runs the mixins
	 */
	PointNotes(Map<Key, Point> points, Budget budget, ClassIndex world, String target, int level) {
		this.level = level;
		this.points = points;
		this.budget = budget;
		this.world = world;
		this.target = target;
	}

	/** That a handler goes into a method. */
	void injector(String mixin, MethodNode handler, MethodNode method) {
		put(new Key(mixin, handler.name + handler.desc, method.name + method.desc, -1), Kind.PICKED, List.of());
	}

	/** That which methods a handler goes into can't be told, so it may be any of them. */
	void anyMethod(String mixin, MethodNode handler) {
		put(new Key(mixin, handler.name + handler.desc, "", 0), Kind.WHOLE, List.of());
	}

	/**
	 * What one {@code @At} or {@code @Constant} of a handler picks.
	 *
	 * @param picked null where that can't be told
	 */
	void point(String mixin, MethodNode handler, MethodNode method, int index, AnnotationNode at, List<AbstractInsnNode> picked) {
		AnnotationNode injector = InjectorType.annotation(handler);
		String value = Annotations.string(at, "value", "").replaceFirst(":(FIRST|LAST|ONE|ALL)$", "");
		Key key = new Key(mixin, handler.name + handler.desc, method.name + method.desc, index);
		List<LocalWant> wants = LocalWant.of(mixin, target, handler, injector, method);
		LocalWant changed = LocalWant.changed(mixin, target, handler, injector);
		boolean isShiftedAmiss = level < MixinLevel.V0_16_5 && forgetsSpecifier(at, injector);
		if (isShiftedAmiss || level < MixinLevel.V0_17_1 && method.name.startsWith("<") && countsInitialisers(value, at, injector)) {
			put(key, Kind.WHOLE, List.of());
			return;
		}
		if (value.equals("LOAD") || value.equals("STORE")) {
			variables(key, handler, injector, method, at, value.equals("LOAD"), changed, wants);
			return;
		}
		if (changed != null && !changed.isArgsOnly()) wants.add(changed);
		// The start of a method is the start of it, whatever is there.
		boolean isStart = value.equals("HEAD") || value.equals("CTOR_HEAD");
		if (picked == null) {
			if (!isStart || !wants.isEmpty()) put(key, Kind.WHOLE, List.of());
			return;
		}
		Map<AbstractInsnNode, Integer> places = places(method);
		budget.spend(1L + picked.size());
		List<Integer> found = picked.stream().map(places::get).toList();
		if (!wants.isEmpty() && !found.isEmpty()) {
			MixinLocals there = locals(method);
			if (there == null) {
				put(key, Kind.WHOLE, List.of());
				return;
			}
			seen(key, wants, found, there, found.stream().map(place -> node(there, place, at, value)).toList());
		}
		if (isStart) return;
		// What is run at every way out still is; the last return is another matter, as the platform may add one behind it.
		if (isEnd(value, at, method, picked)) {
			if (value.equals("TAIL")) put(key, Kind.END, found);
			return;
		}
		if (Annotations.constant(at, "shift", "NONE").equals("BY")) {
			List<Integer> shifted = new ArrayList<>();
			for (int place : found) {
				shifted.add(place);
				shifted.add(place + Annotations.number(at, "by", 0));
			}
			found = shifted;
		}
		put(key, Kind.PICKED, found);
	}

	/**
	 * The loads or stores picked: for {@code @ModifyVariable} those of the variable its annotation tells, as Mixin asks at
	 * each, of which the {@code @At} may count one; for any other injector all of them.
	 */
	private void variables(Key key, MethodNode handler, AnnotationNode injector, MethodNode method, AnnotationNode at, boolean load,
			LocalWant changed, List<LocalWant> wants) {
		int first = load ? Opcodes.ILOAD : Opcodes.ISTORE;
		int only = Annotations.number(at, "opcode", -1);
		Type returned = Type.getReturnType(handler.desc);
		if (only < 0 && returned.getSort() != Type.VOID) only = returned.getOpcode(first);
		MixinLocals there = changed != null || !wants.isEmpty() ? locals(method) : null;
		if (there == null && (changed != null || !wants.isEmpty())) {
			put(key, Kind.WHOLE, List.of());
			return;
		}
		List<Integer> found = new ArrayList<>();
		List<AbstractInsnNode> nodes = new ArrayList<>();
		int place = -1;
		AbstractInsnNode pending = null;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn.getOpcode() < 0) continue;
			place++;
			// Mixin asks about a store at what follows it, and doesn't look for another store there.
			if (!load && pending != null && insn.getPrevious() == pending) continue;
			if (!(insn instanceof VarInsnNode variable) || insn.getOpcode() < first || insn.getOpcode() > first + Opcodes.ALOAD - Opcodes.ILOAD
					|| only >= 0 && insn.getOpcode() != only) continue;
			pending = insn;
			// A store is asked about, and injected, behind it.
			AbstractInsnNode node = there == null ? null : load ? there.instruction(place) : there.instruction(place).getNext();
			if (changed != null) {
				Variable[] variables = there.at(node);
				budget.spend(1L + variables.length);
				List<Variable> taken = changed.of(there, variables);
				if (taken.size() != 1 || taken.get(0).slot() != variable.var) continue;
			}
			found.add(place);
			nodes.add(node);
		}
		int ordinal = Annotations.number(at, "ordinal", -1);
		// A slice, which isn't looked for here, bounds what an ordinal counts; the old rules look through the whole method.
		boolean counted = changed != null && ordinal >= 0 && (level < MixinLevel.V0_10_0 || Annotations.annotations(injector, "slice").isEmpty());
		// The variable it changes is used somewhere in a method it works on: not finding that says it can't be told.
		if (changed != null && (found.isEmpty() || counted && ordinal >= found.size())) {
			put(key, Kind.WHOLE, List.of());
			return;
		}
		if (counted) {
			found = List.of(found.get(ordinal));
			nodes = List.of(nodes.get(ordinal));
		}
		put(key, changed != null && (ordinal < 0 || counted) ? Kind.PICKED : Kind.VARIABLES, found);
		if (!wants.isEmpty()) seen(key, wants, found, there, nodes);
	}

	/** What each parameter that takes variables finds at each instruction picked. */
	private void seen(Key key, List<LocalWant> wants, List<Integer> places, MixinLocals there, List<AbstractInsnNode> nodes) {
		for (int i = 0; i < wants.size(); i++) {
			LocalWant want = wants.get(i);
			List<List<Variable>> taken = new ArrayList<>();
			boolean guessed = false;
			boolean missing = false;
			for (AbstractInsnNode node : nodes) {
				Variable[] variables = there.at(node);
				budget.spend(1L + variables.length);
				List<Variable> found = want.of(there, variables);
				guessed |= found.isEmpty() && MixinLocals.hasMadeUp(variables);
				missing |= found.isEmpty() && !want.mayBeThere(there, variables);
				taken.add(found);
			}
			// Each parameter at each point has a number of its own, apart from those of the points and of the handler.
			Key own = new Key(key.mixin(), key.handler(), key.method(), (key.index() + 1) * 1000 + i);
			budget.spend(1L + places.size());
			points.put(own, new Point(want.isNamed() ? Kind.NAMED : Kind.LOCAL, places, taken, guessed, missing));
		}
	}

	/**
	 * Whether an {@code @At} that picks one of several by a specifier picks another below 0.16.5: from there on a shifted one
	 * keeps its specifier, before that it takes all, and as the end of a slice the first.
	 */
	private static boolean forgetsSpecifier(AnnotationNode at, AnnotationNode injector) {
		if (isShifted(at) && Annotations.string(at, "value", "").matches(".*:(FIRST|LAST|ONE)")) return true;
		for (AnnotationNode slice : Annotations.annotations(injector, "slice")) {
			for (String end : new String[] {"from", "to"}) {
				if (Annotations.value(slice, end) instanceof AnnotationNode bound && isShifted(bound)
						&& Annotations.string(bound, "value", "").endsWith(":LAST")) return true;
			}
		}
		return false;
	}

	/**
	 * Whether what an {@code @At} counts to in a constructor may lie further along below 0.17.1: there Mixin merges the mixins'
	 * field initialisers into it before it looks for injection points, so what they call and write counts too, and may end a
	 * slice. Which mods' mixins bring some isn't known here.
	 */
	private static boolean countsInitialisers(String value, AnnotationNode at, AnnotationNode injector) {
		if (!Annotations.annotations(injector, "slice").isEmpty()) return true;
		// An initialiser has no return in it.
		if (value.equals("HEAD") || value.equals("CTOR_HEAD") || value.equals("RETURN") || value.equals("TAIL")) return false;
		return Annotations.number(at, "ordinal", -1) >= 0 || Annotations.constant(at, "shift", "NONE").equals("BY")
				|| Annotations.string(at, "value", "").matches(".*:(FIRST|LAST|ONE)");
	}

	private static boolean isShifted(AnnotationNode at) {
		return !Annotations.constant(at, "shift", "NONE").equals("NONE");
	}

	/** The instruction, label or frame that Mixin injects at, which an {@code @At} may move away from the one picked. */
	private static AbstractInsnNode node(MixinLocals locals, int place, AnnotationNode at, String value) {
		AbstractInsnNode node = locals.instruction(place);
		if (value.equals("INVOKE_ASSIGN") && node.getNext() != null) {
			node = node.getNext();
			if (node instanceof VarInsnNode && node.getOpcode() >= Opcodes.ISTORE && node.getNext() != null) node = node.getNext();
		}
		int by = switch (Annotations.constant(at, "shift", "NONE")) {
			case "BEFORE" -> -1;
			case "AFTER" -> 1;
			case "BY" -> Annotations.number(at, "by", 0);
			default -> 0;
		};
		for (; by > 0 && node.getNext() != null; by--) node = node.getNext();
		for (; by < 0 && node.getPrevious() != null; by++) node = node.getPrevious();
		return node;
	}

	/** What Mixin finds in the method's variables; null where the class can't be read. */
	private MixinLocals locals(MethodNode method) {
		String name = method.name + method.desc;
		MixinLocals found = locals.get(name);
		if (found != null) return found;
		if (expanded == null) {
			expanded = world.readNode(target, ClassReader.EXPAND_FRAMES);
			written = world.readNode(target, 0);
			if (expanded == null || written == null) return null;
			for (MethodNode one : expanded.methods) budget.spend(1L + one.instructions.size());
		}
		MethodNode full = named(expanded, name);
		MethodNode compact = named(written, name);
		if (full == null || compact == null) return null;
		List<FrameNode> frames = new ArrayList<>();
		for (AbstractInsnNode insn : compact.instructions) {
			if (insn instanceof FrameNode frame) frames.add(frame);
		}
		found = new MixinLocals(target, full, frames, budget, level);
		locals.put(name, found);
		return found;
	}

	private static MethodNode named(ClassNode type, String name) {
		return type == null ? null : type.methods.stream().filter(method -> name.equals(method.name + method.desc)).findFirst().orElse(null);
	}

	private boolean isEnd(String value, AnnotationNode at, MethodNode method, List<AbstractInsnNode> picked) {
		boolean isTail = value.equals("TAIL");
		if (!isTail && !value.equals("RETURN") || Annotations.constant(at, "shift", "NONE").equals("BY")) return false;
		List<AbstractInsnNode> returns = new ArrayList<>();
		for (AbstractInsnNode insn : places(method).keySet()) {
			if (insn.getOpcode() >= Opcodes.IRETURN && insn.getOpcode() <= Opcodes.RETURN) returns.add(insn);
		}
		if (isTail) return picked.size() == 1 && returns.stream().allMatch(insn -> places(method).get(insn) <= places(method).get(picked.get(0)));
		return Annotations.number(at, "ordinal", -1) < 0 && picked.size() == returns.size();
	}

	private Map<AbstractInsnNode, Integer> places(MethodNode method) {
		return positions.computeIfAbsent(method, key -> {
			budget.spend(1L + key.instructions.size());
			Map<AbstractInsnNode, Integer> places = new IdentityHashMap<>();
			for (AbstractInsnNode insn : key.instructions) {
				if (insn.getOpcode() >= 0) places.put(insn, places.size());
			}
			return places;
		});
	}

	/** The methods that are in the class once the mixin is, and take the place of any of the same name. */
	void declared(MixinClass mixin) {
		List<MixinClass.SoftInterface> soft = mixin.softInterfaces();
		for (MethodNode method : mixin.node().methods) {
			budget.spend(1L + soft.size());
			boolean isGenerated = (method.access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) != 0 || method.name.startsWith("<");
			boolean isOwn = (method.access & Opcodes.ACC_PRIVATE) != 0 && Annotations.mixin(method, "Unique") != null;
			if (isGenerated || isOwn || InjectorType.annotation(method) != null || MixinClass.isAccessor(method)) continue;
			if (Annotations.mixin(method, "Shadow") != null || Annotations.mixin(method, "Intrinsic") != null) continue;
			put(new Key(mixin.name(), "", Additions.entry(mixin, soft, method, target, budget), 0), Kind.WHOLE, List.of());
		}
	}

	private void put(Key key, Kind kind, List<Integer> found) {
		budget.spend(1L + found.size());
		points.put(key, new Point(kind, found, List.of(), false, false));
	}
}
