package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/** What a mixin puts into its target, written as {@code ClassIndex}'s additions are. */
final class Additions {
	private Additions() {
	}

	static List<String> of(MixinClass mixin, TargetClass target) {
		List<String> additions = new ArrayList<>();
		// An accessor mixin is itself the interface the target gets; any other mixin passes its own interfaces on.
		if (mixin.kind() == MixinClass.Kind.ACCESSOR) {
			additions.add(mixin.name());
		} else {
			additions.addAll(mixin.node().interfaces);
			for (MixinClass.SoftInterface soft : mixin.softInterfaces()) additions.add(soft.name());
			for (FieldNode field : mixin.node().fields) {
				if ((field.access & Opcodes.ACC_SYNTHETIC) != 0 || Annotations.mixin(field, "Shadow") != null) continue;
				additions.add(field.name + ":" + mixin.retypeField(field.desc, target.name()));
			}
		}
		for (MethodNode method : mixin.node().methods) method(mixin, target, method, additions);
		return additions;
	}

	private static void method(MixinClass mixin, TargetClass target, MethodNode method, List<String> additions) {
		boolean synthetic = (method.access & Opcodes.ACC_SYNTHETIC) != 0 && (method.access & Opcodes.ACC_BRIDGE) == 0;
		if (synthetic || method.name.startsWith("<") || InjectorType.annotation(method) != null
				|| Annotations.mixin(method, "Shadow") != null || Annotations.mixin(method, "Overwrite") != null) return;
		boolean abstractOnly = (method.access & Opcodes.ACC_ABSTRACT) != 0 && !MixinClass.isAccessor(method);
		if (abstractOnly && !target.isInterface()) return;
		String name = method.name;
		for (MixinClass.SoftInterface soft : mixin.softInterfaces()) {
			if (!soft.prefix().isEmpty() && name.startsWith(soft.prefix())) name = name.substring(soft.prefix().length());
		}
		additions.add(name + mixin.retypeMethod(method.desc, target.name()));
	}
}
