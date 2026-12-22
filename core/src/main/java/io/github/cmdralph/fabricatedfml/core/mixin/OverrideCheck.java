package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex.ClassInfo;

/** The JVM loads no class with a method that overrides a final one, and Mixin doesn't look for those above the target. */
final class OverrideCheck {
	private static final int NOT_INHERITED = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC;

	private OverrideCheck() {
	}

	static void check(CheckContext context, MixinClass mixin, TargetClass target) {
		if (target.isInterface()) return;
		List<MixinClass.SoftInterface> soft = mixin.softInterfaces();
		for (MethodNode method : mixin.node().methods) {
			if ((method.access & NOT_INHERITED) != 0 || !Additions.isAdded(method)) continue;
			String entry = Additions.entry(mixin, soft, method, target.name(), context.budget());
			String owner = finalAbove(context, target, entry);
			if (owner == null) continue;
			context.findings().addForJvm(mixin.name(), target.name(), "the mixin adds " + entry + ", which is final in its superclass " + owner);
			return;
		}
	}

	/** The nearest superclass whose method the target's would override although it is final, or null. */
	private static String finalAbove(CheckContext context, TargetClass target, String entry) {
		Set<String> seen = new HashSet<>();
		for (String name = target.info().superName(); name != null && seen.add(name);) {
			context.budget().spend(1);
			ClassInfo info = context.world().get(name);
			if (info == null) return null;
			Integer access = info.methodAccess(entry);
			boolean isOverridden = access != null && (access & NOT_INHERITED) == 0 && ((access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0
					|| InterfaceChecks.packageOf(name).equals(InterfaceChecks.packageOf(target.name())));
			if (isOverridden && (access & Opcodes.ACC_FINAL) != 0) return name;
			name = info.superName();
		}
		return null;
	}
}
