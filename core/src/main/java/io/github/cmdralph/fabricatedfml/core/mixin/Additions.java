package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/** What a mixin puts into its target, written as {@code ClassIndex}'s additions are. */
public final class Additions {
	private Additions() {
	}

	/** What a mixin of ours adds, by target. It is taken to fit: nothing is checked. */
	public static Map<String, List<String>> of(String name, byte[] data) {
		MixinClass mixin = MixinClass.read(name, data, Refmap.NONE, new Findings("", false, false));
		if (mixin == null) throw new IllegalArgumentException(name + " is not a mixin");
		boolean isInterface = mixin.kind() != MixinClass.Kind.CLASS;
		Map<String, List<String>> additions = new LinkedHashMap<>();
		Budget unlimited = new Budget(Long.MAX_VALUE);
		for (String target : mixin.targets()) additions.put(target, of(mixin, target, isInterface, unlimited, unlimited));
		return additions;
	}

	/** What an interface costs besides its name: the results of all mods that use the target keep it. */
	private static final int INTERFACE = 100;

	/**
	 * @param length pays for the characters of what is added
	 * @param work   pays for looking through the mixin
	 */
	static List<String> of(MixinClass mixin, String target, boolean targetIsInterface, Budget length, Budget work) {
		List<String> additions = new ArrayList<>();
		length.spend(1L + target.length());
		List<MixinClass.SoftInterface> soft = mixin.softInterfaces();
		work.spend(1L + soft.size());
		// An accessor mixin is itself the interface the target gets; any other mixin passes its own interfaces on.
		if (mixin.kind() == MixinClass.Kind.ACCESSOR) {
			length.spend(INTERFACE + mixin.name().length());
			additions.add(mixin.name());
		} else {
			additions.addAll(mixin.interfaces());
			for (String type : additions) length.spend(INTERFACE + type.length());
			for (FieldNode field : mixin.node().fields) {
				if (isCompilers(field.access) || Annotations.mixin(field, "Shadow") != null) continue;
				length.spend(2L + field.name.length());
				additions.add(field.name + ":" + mixin.retypeField(field.desc, target, length));
			}
		}
		for (MethodNode method : mixin.node().methods) {
			if (!isAdded(method, targetIsInterface)) continue;
			work.spend(1L + soft.size());
			length.spend(1L + method.name.length());
			String name = method.name;
			for (MixinClass.SoftInterface one : soft) {
				if (!one.prefix().isEmpty() && name.startsWith(one.prefix())) name = name.substring(one.prefix().length());
			}
			additions.add(name + mixin.retypeMethod(method.desc, target, length));
		}
		return additions;
	}

	/** A lambda and the like. A synthetic member that isn't private is one marked so for Mixin to take it although it is static. */
	private static boolean isCompilers(int access) {
		return (access & Opcodes.ACC_SYNTHETIC) != 0 && (access & Opcodes.ACC_PRIVATE) != 0;
	}

	private static boolean isAdded(MethodNode method, boolean targetIsInterface) {
		if (isCompilers(method.access) || method.name.startsWith("<") || InjectorType.annotation(method) != null
				|| Annotations.mixin(method, "Shadow") != null || Annotations.mixin(method, "Overwrite") != null) return false;
		boolean abstractOnly = (method.access & Opcodes.ACC_ABSTRACT) != 0 && !MixinClass.isAccessor(method);
		return !abstractOnly || targetIsInterface;
	}
}
