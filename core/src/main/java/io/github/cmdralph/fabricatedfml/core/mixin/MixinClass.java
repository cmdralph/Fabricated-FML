package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.mixin.Findings.Failure;

/**
 * A mixin class as written.
 *
 * @param targets the classes it names, by class literal or by name
 * @param pseudo  whether its targets may be absent
 */
record MixinClass(String name, ClassNode node, List<String> targets, boolean pseudo, Refmap refmap) {
	/** What Mixin takes a mixin for, which decides what it may target and what it adds. */
	enum Kind {
		CLASS,
		INTERFACE,
		/** An interface of accessors and invokers only. */
		ACCESSOR
	}

	/** Reads a mixin class, or reports why Mixin would refuse it and returns {@code null}. */
	static MixinClass read(String name, byte[] data, Refmap refmap, Findings findings) {
		ClassBytesSource bytes = requested -> data;
		ClassNode node = bytes.readNode(name, ClassReader.SKIP_FRAMES);
		if (node == null || !name.equals(node.name)) {
			findings.add(Failure.MIXIN, name, "", "the mixin class is corrupt");
			return null;
		}
		AnnotationNode mixin = Annotations.mixin(node, "Mixin");
		if (mixin == null) {
			findings.add(Failure.MIXIN, name, "", "the class is listed as a mixin but has no @Mixin annotation");
			return null;
		}
		Set<String> targets = new LinkedHashSet<>();
		for (Object value : Annotations.list(mixin, "value")) {
			if (value instanceof Type type && type.getSort() == Type.OBJECT) targets.add(type.getInternalName());
		}
		for (String target : Annotations.strings(mixin, "targets")) targets.add(className(refmap.resolve(name, target)));
		if (targets.isEmpty()) {
			findings.add(Failure.MIXIN, name, "", "the mixin names no target");
			return null;
		}
		return new MixinClass(name, node, List.copyOf(targets), Annotations.mixin(node, "Pseudo") != null, refmap);
	}

	/** The internal name a class is written by: {@code a.b.C}, {@code a/b/C} or {@code La/b/C;}. */
	static String className(String written) {
		String name = written.strip();
		if (name.startsWith("L") && name.endsWith(";")) name = name.substring(1, name.length() - 1);
		return name.replace('.', '/');
	}

	String resolve(String reference) {
		return refmap.resolve(name, reference);
	}

	Kind kind() {
		if ((node.access & Opcodes.ACC_INTERFACE) == 0) return Kind.CLASS;
		for (MethodNode method : node.methods) {
			if ((method.access & Opcodes.ACC_SYNTHETIC) != 0 || method.name.startsWith("<")) continue;
			if (!isAccessor(method)) return Kind.INTERFACE;
		}
		return Kind.ACCESSOR;
	}

	static boolean isAccessor(MethodNode method) {
		return Annotations.mixin(method, "gen/Accessor") != null || Annotations.mixin(method, "gen/Invoker") != null;
	}

	/** A type as it reads once merged into the target: the mixin's own type becomes the target's. */
	Type retype(Type type, String target) {
		if (type.getSort() == Type.OBJECT) {
			return type.getInternalName().equals(name) ? Type.getObjectType(target) : type;
		}
		if (type.getSort() == Type.ARRAY) {
			Type element = retype(type.getElementType(), target);
			return element.equals(type.getElementType()) ? type : Type.getType("[".repeat(type.getDimensions()) + element.getDescriptor());
		}
		return type;
	}

	/** At most how long a descriptor is once retyped: it may name the mixin thousands of times, and a target's name be long. */
	long retypedLength(String desc, String target) {
		String own = "L" + name + ";";
		long length = desc.length();
		for (int i = desc.indexOf(own); i >= 0; i = desc.indexOf(own, i + own.length())) length += target.length();
		return length;
	}

	String retypeField(String desc, String target, Budget budget) {
		budget.spend(retypedLength(desc, target));
		return retype(Type.getType(desc), target).getDescriptor();
	}

	String retypeMethod(String desc, String target, Budget budget) {
		budget.spend(retypedLength(desc, target));
		List<Type> arguments = new ArrayList<>();
		for (Type argument : Type.getArgumentTypes(desc)) arguments.add(retype(argument, target));
		return Type.getMethodDescriptor(retype(Type.getReturnType(desc), target), arguments.toArray(Type[]::new));
	}

	/** The interfaces it extends, but not the target itself: Mixin passes over that one, except in an accessor. */
	List<String> interfaces(String target) {
		List<String> interfaces = new ArrayList<>(node.interfaces);
		softInterfaces().forEach(one -> interfaces.add(one.name()));
		if (kind() != Kind.ACCESSOR) interfaces.removeIf(target::equals);
		return interfaces;
	}

	/** The interfaces {@code @Implements} adds, with the prefix that marks each one's methods. */
	List<SoftInterface> softInterfaces() {
		List<SoftInterface> interfaces = new ArrayList<>();
		for (AnnotationNode declared : Annotations.annotations(Annotations.mixin(node, "Implements"), "value")) {
			if (Annotations.value(declared, "iface") instanceof Type type && type.getSort() == Type.OBJECT) {
				interfaces.add(new SoftInterface(type.getInternalName(), Annotations.string(declared, "prefix", "")));
			}
		}
		return interfaces;
	}

	record SoftInterface(String name, String prefix) {
	}
}
