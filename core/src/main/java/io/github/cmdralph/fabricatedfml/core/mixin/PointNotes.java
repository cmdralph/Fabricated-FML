package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Key;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Kind;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Point;

/** Notes what the injectors of mixins into a class pick in its methods, and which methods the mixins put there. */
final class PointNotes {
	private static final String SUGAR = Annotations.EXTRAS_PACKAGE + "sugar/";
	private static final String REFERENCE = "com/llamalad7/mixinextras/sugar/ref/Local";

	private final Map<Key, Point> points;
	private final Budget budget;
	private final Map<MethodNode, Map<AbstractInsnNode, Integer>> positions = new IdentityHashMap<>();

	PointNotes(Map<Key, Point> points, Budget budget) {
		this.points = points;
		this.budget = budget;
	}

	/** That a handler goes into a method, and which variables it looks for there. */
	void injector(String mixin, MethodNode handler, AnnotationNode injector, InjectorType type, MethodNode method) {
		String name = handler.name + handler.desc;
		String target = method.name + method.desc;
		put(new Key(mixin, name, target, -1), Kind.PICKED, List.of(), null);
		int index = -2;
		if (type == InjectorType.MODIFY_VARIABLE && isByType(injector)) {
			put(new Key(mixin, name, target, index--), Kind.LOCAL, List.of(), Type.getReturnType(handler.desc).getDescriptor());
		}
		// A capture takes all there are.
		if (type == InjectorType.INJECT && HandlerSignature.capturesLocals(injector)) {
			put(new Key(mixin, name, target, index--), Kind.LOCAL, List.of(), null);
		}
		Type[] parameters = Type.getArgumentTypes(handler.desc);
		for (int i = 0; i < parameters.length; i++) {
			AnnotationNode local = sugar(handler, i);
			if (local != null && isByType(local)) put(new Key(mixin, name, target, index--), Kind.LOCAL, List.of(), variable(parameters[i]));
		}
		// Each of these has the variables of the whole method compared.
		budget.spend((-2L - index) * method.instructions.size());
	}

	/** Whether a variable is neither told by its place or name nor among the arguments. */
	private static boolean isByType(AnnotationNode annotation) {
		return !Annotations.flag(annotation, "argsOnly") && Annotations.number(annotation, "index", -1) < 0
				&& Annotations.strings(annotation, "name").isEmpty();
	}

	private static AnnotationNode sugar(MethodNode handler, int parameter) {
		for (List<AnnotationNode>[] annotations : List.of(of(handler.visibleParameterAnnotations), of(handler.invisibleParameterAnnotations))) {
			if (parameter >= annotations.length || annotations[parameter] == null) continue;
			AnnotationNode local = Annotations.find(annotations[parameter], null, SUGAR + "Local;");
			if (local != null) return local;
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	private static List<AnnotationNode>[] of(List<AnnotationNode>[] annotations) {
		return annotations == null ? (List<AnnotationNode>[]) new List<?>[0] : annotations;
	}

	/** The type of the variable a parameter stands for; a reference to one may be written to it. */
	private static String variable(Type parameter) {
		if (parameter.getSort() != Type.OBJECT || !parameter.getInternalName().startsWith(REFERENCE)) return parameter.getDescriptor();
		return switch (parameter.getInternalName().substring(REFERENCE.length())) {
			case "BooleanRef" -> "Z";
			case "ByteRef" -> "B";
			case "CharRef" -> "C";
			case "DoubleRef" -> "D";
			case "FloatRef" -> "F";
			case "IntRef" -> "I";
			case "LongRef" -> "J";
			case "ShortRef" -> "S";
			default -> null;
		};
	}

	/** That which methods a handler goes into can't be told, so it may be any of them. */
	void anyMethod(String mixin, MethodNode handler) {
		put(new Key(mixin, handler.name + handler.desc, "", 0), Kind.WHOLE, List.of(), null);
	}

	/**
	 * What one {@code @At} or {@code @Constant} of a handler picks.
	 *
	 * @param picked null where that can't be told
	 */
	void point(String mixin, MethodNode handler, MethodNode method, int index, AnnotationNode at, List<AbstractInsnNode> picked) {
		if (picked != null) named(mixin, handler, method, index, picked);
		String value = Annotations.string(at, "value", "").replaceFirst(":(FIRST|LAST|ONE|ALL)$", "");
		// The start of a method is the start of it, whatever is there, as is its end; and what is run at every way out still is.
		if (value.equals("HEAD") || value.equals("CTOR_HEAD") || picked != null && isEnd(value, at, method, picked)) return;
		Key key = new Key(mixin, handler.name + handler.desc, method.name + method.desc, index);
		if (value.equals("LOAD") || value.equals("STORE")) {
			AnnotationNode injector = InjectorType.annotation(handler);
			List<String> names = injector == null ? List.of() : Annotations.strings(injector, "name");
			List<Integer> found = variables(method, handler, value.equals("LOAD"), names);
			boolean every = !names.isEmpty() && Annotations.number(at, "ordinal", -1) < 0;
			if (every) put(key, Kind.NAMED, found.isEmpty() ? List.of(-1) : List.of(), null);
			else put(key, Kind.VARIABLES, found, null);
		} else if (picked == null) {
			put(key, Kind.WHOLE, List.of(), null);
		} else {
			Map<AbstractInsnNode, Integer> places = places(method);
			boolean shifted = Annotations.constant(at, "shift", "NONE").equals("BY");
			List<Integer> found = new ArrayList<>();
			budget.spend(1L + picked.size());
			for (AbstractInsnNode insn : picked) {
				int place = places.get(insn);
				found.add(place);
				if (shifted) found.add(place + Annotations.number(at, "by", 0));
			}
			put(key, Kind.PICKED, found, null);
		}
	}

	/** Where the variables that a handler takes by their names aren't there. */
	private void named(String mixin, MethodNode handler, MethodNode method, int index, List<AbstractInsnNode> picked) {
		Type[] parameters = Type.getArgumentTypes(handler.desc);
		for (int i = 0; i < parameters.length; i++) {
			AnnotationNode local = sugar(handler, i);
			List<String> names = local == null ? List.of() : Annotations.strings(local, "name");
			if (names.isEmpty()) continue;
			String type = variable(parameters[i]);
			List<Integer> missing = new ArrayList<>();
			for (AbstractInsnNode insn : picked) {
				if (!isThere(method, insn, names, type)) missing.add(places(method).get(insn));
			}
			// Each parameter at each point has a number of its own, apart from those of the points and of the handler.
			put(new Key(mixin, handler.name + handler.desc, method.name + method.desc, (index + 1) * 1000 + i), Kind.NAMED, missing, null);
		}
	}

	private boolean isThere(MethodNode method, AbstractInsnNode insn, List<String> names, String type) {
		if (method.localVariables == null) return false;
		budget.spend(1L + method.localVariables.size());
		for (LocalVariableNode variable : method.localVariables) {
			if (!names.contains(variable.name) || type != null && !type.equals(variable.desc)) continue;
			int asked = asked(method, insn, variable.index);
			if (method.instructions.indexOf(variable.start) <= asked && asked < method.instructions.indexOf(variable.end)) return true;
		}
		return false;
	}

	/**
	 * Where Mixin asks for the name of the variable in a slot: it goes through the method up to the instruction, and asks anew at
	 * each frame, at each load of the slot and behind each store.
	 */
	private int asked(MethodNode method, AbstractInsnNode insn, int slot) {
		int steps = 1;
		int asked = method.instructions.indexOf(insn);
		for (AbstractInsnNode at = insn; at != null; at = at.getPrevious(), steps++) {
			boolean isStore = at.getOpcode() >= Opcodes.ISTORE && at.getOpcode() <= Opcodes.ASTORE;
			if (at instanceof FrameNode || at instanceof VarInsnNode variable && variable.var == slot && !(isStore && at == insn)) {
				asked = method.instructions.indexOf(isStore ? at.getNext() : at);
				break;
			}
		}
		budget.spend(steps);
		return asked;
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

	/**
	 * The loads or stores an ordinal may count: of the handler's type, where it says one, as far as the variables are named.
	 *
	 * @param names those of the variables that count, or none for all
	 */
	private List<Integer> variables(MethodNode method, MethodNode handler, boolean load, List<String> names) {
		Type type = Type.getReturnType(handler.desc);
		int first = load ? Opcodes.ILOAD : Opcodes.ISTORE;
		int only = type.getSort() == Type.VOID ? -1 : type.getOpcode(first);
		List<Integer> found = new ArrayList<>();
		places(method).forEach((insn, place) -> {
			if (!(insn instanceof VarInsnNode variable) || insn.getOpcode() < first || insn.getOpcode() > first + Opcodes.ALOAD - Opcodes.ILOAD) return;
			if (!names.isEmpty() && !isNamed(method, variable.var, names)) return;
			if (only < 0 || insn.getOpcode() == only && mayBe(method, variable.var, type.getDescriptor())) found.add(place);
		});
		found.sort(null);
		return found;
	}

	private boolean mayBe(MethodNode method, int slot, String type) {
		boolean named = false;
		if (method.localVariables == null) return true;
		budget.spend(1L + method.localVariables.size());
		for (LocalVariableNode variable : method.localVariables) {
			if (variable.index != slot) continue;
			if (variable.desc.equals(type)) return true;
			named = true;
		}
		return !named;
	}

	private static boolean isNamed(MethodNode method, int slot, List<String> names) {
		return method.localVariables != null && method.localVariables.stream().anyMatch(one -> one.index == slot && names.contains(one.name));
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
	void declared(MixinClass mixin, String target) {
		List<MixinClass.SoftInterface> soft = mixin.softInterfaces();
		for (MethodNode method : mixin.node().methods) {
			budget.spend(1L + soft.size());
			boolean isGenerated = (method.access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) != 0 || method.name.startsWith("<");
			boolean isOwn = (method.access & Opcodes.ACC_PRIVATE) != 0 && Annotations.mixin(method, "Unique") != null;
			if (isGenerated || isOwn || InjectorType.annotation(method) != null || MixinClass.isAccessor(method)) continue;
			if (Annotations.mixin(method, "Shadow") != null || Annotations.mixin(method, "Intrinsic") != null) continue;
			put(new Key(mixin.name(), "", Additions.entry(mixin, soft, method, target, budget), 0), Kind.WHOLE, List.of(), null);
		}
	}

	private void put(Key key, Kind kind, List<Integer> found, String type) {
		budget.spend(1L + found.size());
		points.put(key, new Point(kind, found, type));
	}
}
