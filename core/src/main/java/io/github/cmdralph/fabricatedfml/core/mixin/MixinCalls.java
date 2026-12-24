package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The calls that a mixin brings to the methods of a class: by the class's name, by its own where it goes into the class and so
 * stands for it, such as through a {@code @Shadow}, and by an {@code @Invoker}, which others call.
 */
final class MixinCalls {
	private MixinCalls() {
	}

	/** @param calls gets the methods called, as {@code name(args)ret} */
	static void add(MixinClass mixin, String target, Budget budget, Set<String> calls) {
		boolean into = mixin.targets().contains(target);
		Map<String, String> shadows = into ? shadows(mixin, target, budget) : Map.of();
		for (MethodNode method : mixin.node().methods) {
			budget.spend(1L + method.instructions.size());
			String invoked = into ? AccessorCheck.invoked(mixin, method, target, budget) : null;
			if (invoked != null) calls.add(invoked);
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof MethodInsnNode call) {
					add(mixin, target, shadows, call.owner, call.name, call.desc, budget, calls);
				} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
					for (Object argument : dynamic.bsmArgs) {
						if (argument instanceof Handle handle && handle.getDesc().startsWith("(")) {
							add(mixin, target, shadows, handle.getOwner(), handle.getName(), handle.getDesc(), budget, calls);
						}
					}
				}
			}
		}
	}

	private static void add(MixinClass mixin, String target, Map<String, String> shadows, String owner, String name, String desc, Budget budget,
			Set<String> calls) {
		if (owner.equals(target)) {
			calls.add(name + desc);
		} else if (owner.equals(mixin.name()) && mixin.targets().contains(target)) {
			calls.add(shadows.getOrDefault(name, name) + mixin.retypeMethod(desc, target, budget));
		}
	}

	/** The names in the target of the shadows that go by another one, by the name written. */
	private static Map<String, String> shadows(MixinClass mixin, String target, Budget budget) {
		Map<String, String> shadows = new HashMap<>();
		for (MethodNode method : mixin.node().methods) {
			budget.spend(1);
			AnnotationNode shadow = Annotations.mixin(method, "Shadow");
			if (shadow == null) continue;
			String prefix = Annotations.string(shadow, "prefix", "shadow$");
			if (method.name.startsWith(prefix)) shadows.put(method.name, method.name.substring(prefix.length()));
		}
		return shadows;
	}
}
