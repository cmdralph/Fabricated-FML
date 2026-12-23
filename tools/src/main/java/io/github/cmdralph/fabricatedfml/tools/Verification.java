package io.github.cmdralph.fabricatedfml.tools;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.constant.ClassDesc;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/**
 * Asks the JDK's bytecode verifier whether code would pass in the game as it is at runtime, without the platform's changed
 * superclasses. A method that fails would stop its whole class from loading.
 */
public final class Verification {
	private final ClassHierarchyResolver hierarchy;

	/**
	 * @param classes what is there at runtime: the game, the platform's own classes and those added to the game. A game
	 *                class that isn't among them isn't there; a library's class that isn't passes as anything.
	 */
	public Verification(ClassIndex classes) {
		hierarchy = desc -> {
			String descriptor = desc.descriptorString();
			String name = descriptor.substring(1, descriptor.length() - 1);
			ClassIndex.ClassInfo info = classes.get(name);
			if (info == null) return PlatformTweaks.TWEAKABLE.test(name) ? null : ClassHierarchyResolver.ClassHierarchyInfo.ofInterface();
			if ((info.access() & Opcodes.ACC_INTERFACE) != 0) return ClassHierarchyResolver.ClassHierarchyInfo.ofInterface();
			return ClassHierarchyResolver.ClassHierarchyInfo.ofClass(info.superName() == null ? null : ClassDesc.ofInternalName(info.superName()));
		};
	}

	/** Why the class doesn't verify, or null when it does. */
	public String check(byte[] bytes) {
		String failure = failure(bytes);
		return failure == null ? null : brief(failure);
	}

	/** The same with all of the first line, which ends with the types that don't fit however long the method's name is. */
	public String failure(byte[] bytes) {
		try {
			List<VerifyError> errors = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(hierarchy)).verify(bytes);
			return errors.isEmpty() ? null : firstLine(errors.get(0).getMessage());
		} catch (IllegalArgumentException e) {
			return firstLine(e.getMessage());
		}
	}

	/**
	 * Everything that doesn't verify, without where in its method it is. Code of the game's own can fail here for the
	 * libraries that are unknown, and does so whether or not something was added around it.
	 */
	Set<String> errors(byte[] bytes) {
		return ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(hierarchy)).verify(bytes).stream()
				.map(error -> brief(error.getMessage().replaceAll(" @\\d+", ""))).collect(Collectors.toCollection(LinkedHashSet::new));
	}

	/** Checks methods as they would stand in a class: its name, access and supertypes, and nothing else of it. */
	String check(ClassNode as, List<String> interfaces, List<MethodNode> methods) {
		ClassNode node = new ClassNode();
		node.visit(as.version, as.access, as.name, null, as.superName, interfaces.toArray(String[]::new));
		node.fields.addAll(as.fields);
		node.methods.addAll(methods);
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return check(writer.toByteArray());
	}

	private static String firstLine(String message) {
		return String.valueOf(message).lines().findFirst().orElse("");
	}

	private static String brief(String line) {
		return line.length() > 300 ? line.substring(0, 300) : line;
	}
}
