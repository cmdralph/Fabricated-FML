package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.HashSet;
import java.util.Set;

import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.mixin.Findings.Failure;

/**
 * Whether a mixin may go into its target at all: a class into a class, an interface into an interface, and a mixin's own
 * superclass among the target's.
 */
final class HierarchyCheck {
	private static final String OBJECT = "java/lang/Object";

	private HierarchyCheck() {
	}

	static void check(CheckContext context, MixinClass mixin, TargetClass target) {
		MixinClass.Kind kind = mixin.kind();
		if (kind == MixinClass.Kind.INTERFACE && !target.isInterface()) {
			context.findings().add(Failure.MIXIN, mixin.name(), target.name(), "an interface mixin targets a class");
			return;
		}
		if (kind == MixinClass.Kind.CLASS && target.isInterface()) {
			context.findings().add(Failure.MIXIN, mixin.name(), target.name(), "a class mixin targets an interface");
			return;
		}
		String superName = mixin.node().superName;
		// An enum extension's superclass is java/lang/Enum by construction.
		if (superName == null || superName.equals(OBJECT) || (mixin.node().access & Opcodes.ACC_ENUM) != 0) return;
		if (kind != MixinClass.Kind.CLASS) {
			context.findings().add(Failure.MIXIN, mixin.name(), target.name(), "an interface mixin has the superclass " + superName);
			return;
		}
		Boolean above = isAbove(context.world(), target, superName);
		if (Boolean.FALSE.equals(above) && !isMixinOfASuperclass(context, target, superName)) {
			context.findings().add(Failure.MIXIN, mixin.name(), target.name(),
					"the mixin's superclass " + superName + " is not a superclass of " + target.name());
		}
	}

	/** Whether {@code name} is a superclass of the target; {@code null} where the chain leaves the index. */
	private static Boolean isAbove(ClassIndex world, TargetClass target, String name) {
		Set<String> seen = new HashSet<>();
		String current = target.info().superName();
		while (current != null && seen.add(current)) {
			if (current.equals(name)) return true;
			ClassIndex.ClassInfo info = world.get(current);
			if (info == null) return null;
			current = info.superName();
		}
		return false;
	}

	/** A mixin may extend another mixin, where that one goes into a superclass of the target. */
	private static boolean isMixinOfASuperclass(CheckContext context, TargetClass target, String superName) {
		for (String parent : context.mixinTargets(superName)) {
			if (!Boolean.FALSE.equals(isAbove(context.world(), target, parent))) return true;
		}
		return false;
	}
}
