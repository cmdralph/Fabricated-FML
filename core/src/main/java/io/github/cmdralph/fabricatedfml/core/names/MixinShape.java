package io.github.cmdralph.fabricatedfml.core.names;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.Fence;

/**
 * What of a mixin class decides whose its members are and what they are called.
 *
 * @param targets  the classes that it is applied to
 * @param above    the classes to look through for a member of it: its targets, then its own superclass and interfaces
 * @param prefixes by name and descriptor, the start of a method's name that isn't part of what the game calls it
 */
record MixinShape(List<String> targets, List<String> above, Map<String, String> prefixes) {
	static final String PACKAGE = "Lorg/spongepowered/asm/mixin/";

	/**
	 * The shape of a class, or null if it is no mixin.
	 *
	 * @param references the class's refmap, which may stand for the targets that it names
	 */
	static MixinShape read(ClassNode node, Map<String, String> references) {
		AnnotationNode mixin = find(node.visibleAnnotations, node.invisibleAnnotations, "Mixin");
		if (mixin == null) return null;
		Set<String> above = new LinkedHashSet<>();
		for (Object target : list(value(mixin, "value"))) {
			if (target instanceof Type type && type.getSort() == Type.OBJECT) above.add(type.getInternalName());
		}
		for (Object target : list(value(mixin, "targets"))) {
			if (target instanceof String written) above.add(internalName(references.getOrDefault(written, written)));
		}
		List<String> targets = List.copyOf(above);
		if (node.superName != null) above.add(node.superName);
		above.addAll(node.interfaces);

		List<String> soft = new ArrayList<>();
		for (Object declared : list(value(find(node.visibleAnnotations, node.invisibleAnnotations, "Implements"), "value"))) {
			if (!(declared instanceof AnnotationNode one)) continue;
			if (value(one, "iface") instanceof Type type && type.getSort() == Type.OBJECT) above.add(type.getInternalName());
			if (value(one, "prefix") instanceof String prefix) soft.add(prefix);
		}
		Map<String, String> prefixes = new HashMap<>();
		for (MethodNode method : node.methods) {
			// A class can have thousands of methods and as many prefixes.
			Fence.check();
			AnnotationNode shadow = find(method.visibleAnnotations, method.invisibleAnnotations, "Shadow");
			List<String> possible = soft;
			if (shadow != null) possible = List.of(value(shadow, "prefix") instanceof String own ? own : "shadow$");
			for (String prefix : possible) {
				if (method.name.startsWith(prefix)) prefixes.put(method.name + method.desc, prefix);
			}
		}
		return new MixinShape(targets, List.copyOf(above), Map.copyOf(prefixes));
	}

	/** The internal name of a class written as {@code a.b.C}, {@code a/b/C} or {@code La/b/C;}. */
	private static String internalName(String written) {
		String name = written.strip();
		if (name.startsWith("L") && name.endsWith(";")) name = name.substring(1, name.length() - 1);
		return name.replace('.', '/');
	}

	/** The annotation {@code org.spongepowered.asm.mixin.<name>} among those given, or null. */
	static AnnotationNode find(List<AnnotationNode> visible, List<AnnotationNode> invisible, String name) {
		String desc = PACKAGE + name + ";";
		for (List<AnnotationNode> annotations : Arrays.asList(visible, invisible)) {
			if (annotations == null) continue;
			for (AnnotationNode annotation : annotations) {
				if (desc.equals(annotation.desc)) return annotation;
			}
		}
		return null;
	}

	/** An attribute of an annotation, or null where it isn't written. */
	static Object value(AnnotationNode annotation, String name) {
		if (annotation == null || annotation.values == null) return null;
		for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
			if (name.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
		}
		return null;
	}

	/** An array attribute's values; a single one is an array of one. */
	static List<?> list(Object value) {
		if (value == null) return List.of();
		return value instanceof List<?> list ? list : List.of(value);
	}
}
