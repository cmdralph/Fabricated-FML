package io.github.cmdralph.fabricatedfml.core.forge;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.names.Names;

/**
 * Takes out what {@code @OnlyIn} marks as the other side's, which mods count on: what is left may name classes that only
 * that side has. Ported from Forge's {@code RuntimeDistCleaner} (see NOTICE).
 */
final class DistCleaner implements ClassPass {
	private static final String ONLY_IN = "Lnet/minecraftforge/api/distmarker/OnlyIn;";
	private static final String ONLY_INS = "Lnet/minecraftforge/api/distmarker/OnlyIns;";
	/** Forge follows the lambdas of this factory only, not those of {@code altMetafactory}. */
	private static final Handle LAMBDAS = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
			"(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
					+ "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",
			false);

	@Override
	public boolean handles(String name, Side side) {
		if (name.startsWith("net/minecraftforge/")) return false;
		// The game's classes mark nothing as the server's.
		return side != Side.CLIENT || !name.startsWith("net/minecraft/") && !name.startsWith("com/mojang/");
	}

	@Override
	public boolean apply(ClassNode type, Side side, Names.Supertypes supertypes) throws WrongSideException {
		if (isElsewhere(type.visibleAnnotations, side)) {
			throw new WrongSideException("Attempted to load class " + type.name + " for invalid dist " + side.dist);
		}
		Set<String> interfaces = marks(type.visibleAnnotations)
				.filter(mark -> value(mark, "_interface") != null && !side.dist.equals(sideOf(mark)))
				.map(mark -> ((Type) value(mark, "_interface")).getInternalName())
				.collect(Collectors.toSet());
		boolean changed = type.interfaces.removeIf(interfaces::contains);
		// Even a mark for this side goes, as one that names an interface could be read with its class missing.
		changed |= type.visibleAnnotations != null
				&& type.visibleAnnotations.removeIf(mark -> mark.desc.equals(ONLY_IN) || mark.desc.equals(ONLY_INS));
		changed |= type.fields.removeIf(field -> isElsewhere(field.visibleAnnotations, side));
		return removeMethods(type, side) | changed;
	}

	/** The marked methods and the bodies of their lambdas, which may name what the marked ones do. */
	private static boolean removeMethods(ClassNode type, Side side) {
		List<MethodNode> marked = type.methods.stream().filter(method -> isElsewhere(method.visibleAnnotations, side)).toList();
		if (marked.isEmpty()) return false;
		Map<String, List<MethodNode>> synthetic = type.methods.stream()
				.filter(method -> (method.access & Opcodes.ACC_SYNTHETIC) != 0)
				.collect(Collectors.groupingBy(method -> method.name + method.desc));
		Set<MethodNode> gone = new HashSet<>(marked);
		Deque<MethodNode> pending = new ArrayDeque<>(marked);
		while (!pending.isEmpty()) {
			for (AbstractInsnNode instruction = pending.pop().instructions.getFirst(); instruction != null; instruction = instruction.getNext()) {
				if (!(instruction instanceof InvokeDynamicInsnNode dynamic) || !dynamic.bsm.equals(LAMBDAS)) continue;
				Handle lambda = (Handle) dynamic.bsmArgs[1];
				List<MethodNode> bodies = synthetic.remove(lambda.getName() + lambda.getDesc());
				if (bodies == null) continue;
				gone.addAll(bodies);
				pending.addAll(bodies);
			}
		}
		return type.methods.removeIf(gone::contains);
	}

	/** The {@code @OnlyIn}s among the annotations, those that {@code @OnlyIns} holds included. */
	private static Stream<AnnotationNode> marks(List<AnnotationNode> annotations) {
		if (annotations == null) return Stream.empty();
		return annotations.stream().flatMap(annotation -> {
			if (annotation.desc.equals(ONLY_IN)) return Stream.of(annotation);
			if (!annotation.desc.equals(ONLY_INS) || !(value(annotation, "value") instanceof List<?> held)) return Stream.empty();
			return held.stream().map(AnnotationNode.class::cast).filter(mark -> mark.desc.equals(ONLY_IN));
		});
	}

	/** Whether a mark, one that names no interface, gives what bears it to the other side. */
	private static boolean isElsewhere(List<AnnotationNode> annotations, Side side) {
		return marks(annotations).anyMatch(mark -> value(mark, "_interface") == null && !side.dist.equals(sideOf(mark)));
	}

	private static String sideOf(AnnotationNode mark) {
		if (value(mark, "value") instanceof String[] constant && constant.length == 2) return constant[1];
		throw new IllegalStateException("an @OnlyIn names no side");
	}

	private static Object value(AnnotationNode annotation, String name) {
		List<Object> values = annotation.values;
		if (values == null) return null;
		for (int i = 0; i + 1 < values.size(); i += 2) {
			if (name.equals(values.get(i))) return values.get(i + 1);
		}
		return null;
	}
}
