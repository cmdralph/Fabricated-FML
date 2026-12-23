package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** What a mixin puts into its target, written as {@code ClassIndex}'s additions are. */
public final class Additions {
	private Additions() {
	}

	/** What a mixin of ours adds, by target. It is taken to fit: nothing is checked. */
	public static Map<String, List<String>> of(String name, byte[] data) {
		MixinClass mixin = MixinClass.read(name, data, Refmap.NONE, new Findings("", false, false));
		if (mixin == null) throw new IllegalArgumentException(name + " is not a mixin");
		Map<String, List<String>> additions = new LinkedHashMap<>();
		Budget unlimited = new Budget(Long.MAX_VALUE);
		for (String target : mixin.targets()) additions.put(target, of(mixin, target, unlimited, unlimited));
		return additions;
	}

	/** What an interface costs besides its name: the results of all mods that use the target keep it. */
	private static final int INTERFACE = 100;

	/**
	 * @param length pays for the characters of what is added
	 * @param work   pays for looking through the mixin
	 */
	static List<String> of(MixinClass mixin, String target, Budget length, Budget work) {
		List<String> additions = new ArrayList<>();
		length.spend(1L + target.length());
		List<MixinClass.SoftInterface> soft = mixin.softInterfaces();
		work.spend(1L + soft.size());
		// An accessor mixin is itself the interface the target gets; any other mixin passes its own interfaces on.
		if (mixin.kind() == MixinClass.Kind.ACCESSOR) {
			length.spend(INTERFACE + mixin.name().length());
			additions.add(mixin.name());
		} else {
			additions.addAll(mixin.interfaces(target));
			for (String type : additions) length.spend(INTERFACE + type.length());
			for (FieldNode field : mixin.node().fields) {
				if (isCompilers(field.access) || Annotations.mixin(field, "Shadow") != null) continue;
				length.spend(2L + field.name.length());
				additions.add(field.name + ":" + mixin.retypeField(field.desc, target, length));
			}
		}
		for (MethodNode method : mixin.node().methods) {
			boolean isAdded = isAdded(method);
			if (!isAdded && !isOverwrite(method)) continue;
			work.spend(1L + soft.size());
			String entry = entry(mixin, soft, method, target, length);
			additions.add(isAdded ? entry : ClassIndex.REPLACED + entry);
		}
		return additions;
	}

	/** What a method of the mixin is in its target, as {@link #of} writes it. */
	static String entry(MixinClass mixin, List<MixinClass.SoftInterface> soft, MethodNode method, String target, Budget length) {
		length.spend(1L + method.name.length());
		String name = method.name;
		for (MixinClass.SoftInterface one : soft) {
			if (name.startsWith(one.prefix())) name = name.substring(one.prefix().length());
		}
		return name + mixin.retypeMethod(method.desc, target, length);
	}

	/** A lambda and the like. A synthetic member that isn't private is one marked so for Mixin to take it although it is static. */
	private static boolean isCompilers(int access) {
		return (access & Opcodes.ACC_SYNTHETIC) != 0 && (access & Opcodes.ACC_PRIVATE) != 0;
	}

	/** Whether it goes in place of a method of the target, and leaves it open to subclasses. */
	private static boolean isOverwrite(MethodNode method) {
		return (method.access & Opcodes.ACC_FINAL) == 0 && Annotations.mixin(method, "Overwrite") != null;
	}

	/** Whether the target gets the method under its name, whatever it has of that name; Mixin gives a private unique one another. */
	static boolean isWritten(MethodNode method) {
		boolean isAbstract = (method.access & Opcodes.ACC_ABSTRACT) != 0 && !MixinClass.isAccessor(method);
		boolean isRenamed = (method.access & Opcodes.ACC_PRIVATE) != 0 && Annotations.mixin(method, "Unique") != null;
		return isAdded(method) && !isAbstract && !isRenamed && (method.access & Opcodes.ACC_SYNTHETIC) == 0
				&& Annotations.mixin(method, "Intrinsic") == null;
	}

	/** Whether the target gets the method as it is. */
	static boolean isAdded(MethodNode method) {
		return !isCompilers(method.access) && !method.name.startsWith("<") && InjectorType.annotation(method) == null
				&& Annotations.mixin(method, "Shadow") == null && Annotations.mixin(method, "Overwrite") == null;
	}
}
