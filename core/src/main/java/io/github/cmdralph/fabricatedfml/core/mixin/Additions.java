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
		for (String target : mixin.targets()) additions.put(target, of(mixin, target, isInterface));
		return additions;
	}

	static List<String> of(MixinClass mixin, String target, boolean targetIsInterface) {
		List<String> additions = new ArrayList<>();
		// An accessor mixin is itself the interface the target gets; any other mixin passes its own interfaces on.
		if (mixin.kind() == MixinClass.Kind.ACCESSOR) {
			additions.add(mixin.name());
		} else {
			additions.addAll(mixin.node().interfaces);
			for (MixinClass.SoftInterface soft : mixin.softInterfaces()) additions.add(soft.name());
			for (FieldNode field : mixin.node().fields) {
				if ((field.access & Opcodes.ACC_SYNTHETIC) != 0 || Annotations.mixin(field, "Shadow") != null) continue;
				additions.add(field.name + ":" + mixin.retypeField(field.desc, target));
			}
		}
		for (MethodNode method : mixin.node().methods) method(mixin, target, targetIsInterface, method, additions);
		return additions;
	}

	private static void method(MixinClass mixin, String target, boolean targetIsInterface, MethodNode method, List<String> additions) {
		// A lambda; one that isn't private is a member marked so for Mixin to take it although it is static.
		boolean lambda = (method.access & Opcodes.ACC_SYNTHETIC) != 0 && (method.access & Opcodes.ACC_PRIVATE) != 0;
		if (lambda || method.name.startsWith("<") || InjectorType.annotation(method) != null
				|| Annotations.mixin(method, "Shadow") != null || Annotations.mixin(method, "Overwrite") != null) return;
		boolean abstractOnly = (method.access & Opcodes.ACC_ABSTRACT) != 0 && !MixinClass.isAccessor(method);
		if (abstractOnly && !targetIsInterface) return;
		String name = method.name;
		for (MixinClass.SoftInterface soft : mixin.softInterfaces()) {
			if (!soft.prefix().isEmpty() && name.startsWith(soft.prefix())) name = name.substring(soft.prefix().length());
		}
		additions.add(name + mixin.retypeMethod(method.desc, target));
	}
}
