package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe;

/**
 * The {@code @Local} parameters of a mixin's handlers. Those with {@code argsOnly} are checked here, as core's probe passes
 * over them, hooks leaving a method's arguments as they are: MixinExtras chooses among the arguments by type, and by
 * ordinal, index or name where given. The others are only named here, for what core finds of them.
 */
final class HandlerLocals {
	private static final String LOCAL = "Lcom/llamalad7/mixinextras/sugar/Local;";
	private static final String REFERENCES = "com/llamalad7/mixinextras/sugar/ref/Local";

	/**
	 * @param type    the descriptor of the variable wanted, or null where the parameter doesn't say
	 * @param atStart whether the injector runs at the start of a method, or around it, and so goes into every one it names
	 */
	private record Want(String handler, boolean atStart, String type, int ordinal, int index, List<?> names) {
	}

	private final String mixin;
	private final List<Want> wants;

	/** By handler, what each of its other {@code @Local} parameters takes, in their order, which is core's. */
	private final Map<String, List<String>> others;

	private HandlerLocals(String mixin, List<Want> wants, Map<String, List<String>> others) {
		this.mixin = mixin;
		this.wants = wants;
		this.others = others;
	}

	static HandlerLocals of(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.SKIP_CODE);
		List<Want> wants = new ArrayList<>();
		Map<String, List<String>> others = new HashMap<>();
		for (MethodNode method : node.methods) {
			Type[] parameters = Type.getArgumentTypes(method.desc);
			for (int i = 0; i < parameters.length; i++) {
				AnnotationNode local = local(method.visibleParameterAnnotations, i);
				if (local == null) local = local(method.invisibleParameterAnnotations, i);
				if (local == null) continue;
				if (!Boolean.TRUE.equals(value(local, "argsOnly"))) {
					String name = parameters[i].getClassName();
					others.computeIfAbsent(method.name + method.desc, key -> new ArrayList<>())
							.add("@Local " + name.substring(name.lastIndexOf('.') + 1) + " (parameter " + (i + 1) + ")");
					continue;
				}
				wants.add(new Want(method.name + method.desc, isAtStart(method), type(parameters[i]),
						value(local, "ordinal") instanceof Integer ordinal ? ordinal : -1,
						value(local, "index") instanceof Integer index ? index : -1,
						value(local, "name") instanceof List<?> names ? names : List.of()));
			}
		}
		return new HandlerLocals(node.name, wants, others);
	}

	/**
	 * @param handler with its descriptor
	 * @param number  of one among the handler's parameters that core looks for
	 */
	String called(String handler, int number) {
		List<String> parameters = others.getOrDefault(handler, List.of());
		// Past them are what locals = CAPTURE takes.
		return number < parameters.size() ? parameters.get(number) : "what it captures";
	}

	/** Whether one of its injector's {@code @At} is the start of a method, or it has none, as a wrapper of a method. */
	private static boolean isAtStart(MethodNode handler) {
		for (List<AnnotationNode> annotations : Arrays.asList(handler.visibleAnnotations, handler.invisibleAnnotations)) {
			if (annotations == null) continue;
			for (AnnotationNode injector : annotations) {
				Object at = value(injector, "at");
				for (Object one : at instanceof List<?> several ? several : at == null ? List.of() : List.of(at)) {
					Object point = value((AnnotationNode) one, "value");
					if ("HEAD".equals(point) || "CTOR_HEAD".equals(point)) return true;
				}
				if (injector.desc.endsWith("/WrapMethod;")) return true;
			}
		}
		return false;
	}

	/** A reference stands for a variable of the type it is named after; which type a {@code LocalRef<T>} is of isn't read. */
	private static String type(Type declared) {
		if (declared.getSort() != Type.OBJECT || !declared.getInternalName().startsWith(REFERENCES)) return declared.getDescriptor();
		return switch (declared.getInternalName().substring(REFERENCES.length())) {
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

	/** @param points what core noted of the handlers in this class, which says which methods each finds its points in */
	void check(String target, ClassIndex world, Map<MixinProbe.Key, MixinProbe.Point> points, Set<String> faults, Set<String> unchecked) {
		if (wants.isEmpty()) return;
		ClassNode node = world.readNode(target);
		if (node == null) return;
		for (Want want : wants) {
			String handler = want.handler().substring(0, want.handler().indexOf('('));
			// A method in which the injector finds nothing, one of several it names, gives it no variables to take.
			Set<String> methods = new TreeSet<>();
			points.forEach((key, point) -> {
				boolean goesIn = want.atStart() ? key.index() == -1 : key.index() >= 0 && !point.positions().isEmpty();
				if (goesIn && key.handler().equals(want.handler())) methods.add(key.method());
			});
			for (MethodNode method : node.methods) {
				if (!methods.contains(method.name + method.desc)) continue;
				if (want.type() == null) {
					unchecked.add("the type of the argument that " + handler + " takes is not read");
				} else if (!finds(want, target, method)) {
					faults.add("an argument that " + handler + " takes is not there, or not the only one of its type, in " + method.name + method.desc);
				}
			}
		}
	}

	private boolean finds(Want want, String target, MethodNode method) {
		String type = want.type().replace("L" + mixin + ";", "L" + target + ";");
		List<Type> slots = new ArrayList<>();
		int first = 0;
		if ((method.access & Opcodes.ACC_STATIC) == 0) {
			slots.add(Type.getObjectType(target));
			first = 1;
		}
		for (Type argument : Type.getArgumentTypes(method.desc)) {
			slots.add(argument);
			if (argument.getSize() == 2) slots.add(null);
		}
		boolean isImplicit = want.ordinal() < 0 && want.index() < first && want.names().isEmpty();
		int count = 0;
		int chosen = 0;
		for (int slot = 0; slot < slots.size(); slot++) {
			if (slots.get(slot) == null || !slots.get(slot).getDescriptor().equals(type)) continue;
			// An ordinal counts from the first slot, this included.
			int ordinal = count++;
			if (slot < first) continue;
			if (isImplicit || (want.ordinal() > -1 ? want.ordinal() == ordinal
					: want.index() >= first ? want.index() == slot : want.names().contains(variable(method, slot)))) chosen++;
		}
		return isImplicit ? chosen == 1 : chosen > 0;
	}

	/** The name Mixin knows an argument by: where no table says one, {@code var} and the slot. */
	private static String variable(MethodNode method, int slot) {
		if (method.localVariables != null) {
			for (LocalVariableNode variable : method.localVariables) {
				if (variable.index == slot) return variable.name;
			}
		}
		return "var" + slot;
	}

	private static AnnotationNode local(List<AnnotationNode>[] annotations, int parameter) {
		if (annotations == null || parameter >= annotations.length || annotations[parameter] == null) return null;
		return annotations[parameter].stream().filter(annotation -> annotation.desc.equals(LOCAL)).findFirst().orElse(null);
	}

	private static Object value(AnnotationNode annotation, String key) {
		if (annotation.values == null) return null;
		for (int i = 0; i < annotation.values.size(); i += 2) {
			if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
		}
		return null;
	}
}
