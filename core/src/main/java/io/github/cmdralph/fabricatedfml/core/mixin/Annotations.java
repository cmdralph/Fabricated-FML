package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.List;

import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/** Reads annotations. A value of the wrong kind, which only a hand-made class has, counts as left out. */
final class Annotations {
	static final String MIXIN_PACKAGE = "Lorg/spongepowered/asm/mixin/";
	static final String INJECTION_PACKAGE = MIXIN_PACKAGE + "injection/";
	static final String EXTRAS_PACKAGE = "Lcom/llamalad7/mixinextras/";

	private Annotations() {
	}

	/** The annotation {@code org.spongepowered.asm.mixin.<name>} on a method, or {@code null}. */
	static AnnotationNode mixin(MethodNode method, String name) {
		return find(method.visibleAnnotations, method.invisibleAnnotations, MIXIN_PACKAGE + name + ";");
	}

	static AnnotationNode mixin(FieldNode field, String name) {
		return find(field.visibleAnnotations, field.invisibleAnnotations, MIXIN_PACKAGE + name + ";");
	}

	static AnnotationNode mixin(ClassNode type, String name) {
		return find(type.visibleAnnotations, type.invisibleAnnotations, MIXIN_PACKAGE + name + ";");
	}

	static AnnotationNode find(List<AnnotationNode> visible, List<AnnotationNode> invisible, String desc) {
		if (visible != null) {
			for (AnnotationNode annotation : visible) {
				if (desc.equals(annotation.desc)) return annotation;
			}
		}
		if (invisible != null) {
			for (AnnotationNode annotation : invisible) {
				if (desc.equals(annotation.desc)) return annotation;
			}
		}
		return null;
	}

	/** The value of an annotation's attribute, or {@code null} where it isn't written. */
	static Object value(AnnotationNode annotation, String name) {
		if (annotation == null || annotation.values == null) return null;
		for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
			if (name.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
		}
		return null;
	}

	/** Changes an attribute that is written. */
	static void set(AnnotationNode annotation, String name, Object value) {
		for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
			if (name.equals(annotation.values.get(i))) annotation.values.set(i + 1, value);
		}
	}

	static String string(AnnotationNode annotation, String name, String fallback) {
		return value(annotation, name) instanceof String string ? string : fallback;
	}

	static int number(AnnotationNode annotation, String name, int fallback) {
		return value(annotation, name) instanceof Integer number ? number : fallback;
	}

	static boolean flag(AnnotationNode annotation, String name) {
		return Boolean.TRUE.equals(value(annotation, name));
	}

	/** The constant an enum attribute names, or {@code fallback}. */
	static String constant(AnnotationNode annotation, String name, String fallback) {
		return value(annotation, name) instanceof String[] pair && pair.length == 2 ? pair[1] : fallback;
	}

	/** An array attribute's values; a single value is an array of one, and one left out is empty. */
	static List<Object> list(AnnotationNode annotation, String name) {
		Object value = value(annotation, name);
		if (value == null) return List.of();
		if (value instanceof List<?> list) return new ArrayList<>(list);
		return List.of(value);
	}

	static List<String> strings(AnnotationNode annotation, String name) {
		List<String> strings = new ArrayList<>();
		for (Object value : list(annotation, name)) {
			if (value instanceof String string) strings.add(string);
		}
		return strings;
	}

	static List<AnnotationNode> annotations(AnnotationNode annotation, String name) {
		List<AnnotationNode> annotations = new ArrayList<>();
		for (Object value : list(annotation, name)) {
			if (value instanceof AnnotationNode nested) annotations.add(nested);
		}
		return annotations;
	}
}
