package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex.ClassInfo;
import io.github.cmdralph.fabricatedfml.core.mixin.Findings.Failure;

/** The interfaces mixins give their targets. Mixin hardly looks at them; the JVM does, and loads no class with one that doesn't fit. */
final class InterfaceChecks {
	private InterfaceChecks() {
	}

	/** @param from the class or interface that has it */
	private record Link(String from, String name) {
	}

	/** Reports the first interface that keeps the target from loading: one of the mixin's, or one that those extend. */
	static void check(CheckContext context, MixinConfig config, MixinClass mixin, String target) {
		// An accessor is itself the interface the target gets, and has the others.
		String first = mixin.kind() == MixinClass.Kind.ACCESSOR ? mixin.name() : target;
		Set<String> seen = new HashSet<>();
		Deque<Link> open = new ArrayDeque<>();
		for (String name : mixin.interfaces()) {
			if (seen.add(name)) open.add(new Link(first, name));
		}
		while (!open.isEmpty()) {
			Link link = open.poll();
			ClassInfo info = context.world().get(link.name());
			String problem = problem(context, config, link, info);
			if (problem != null) {
				String has = link.from().equals(first) ? "the mixin gives it the interface " : link.from() + ", which the mixin gives it, extends ";
				context.findings().add(Failure.INJECTION, mixin.name(), target, has + link.name() + ", which " + problem);
				return;
			}
			context.budget().spend(1L + info.interfaces().size());
			for (String name : info.ownInterfaces()) {
				if (seen.add(name)) open.add(new Link(link.name(), name));
			}
		}
	}

	private static String problem(CheckContext context, MixinConfig config, Link link, ClassInfo info) {
		if (info == null) return "isn't there";
		if ((info.access() & Opcodes.ACC_INTERFACE) == 0) return "is no interface";
		if (info.permittedSubclasses() != null && !info.permittedSubclasses().contains(link.from())) return "is sealed and doesn't permit it";
		boolean isInside = !config.mixinPackage().isEmpty() && link.name().startsWith(config.internalName(""));
		boolean isOpen = (info.access() & Opcodes.ACC_PUBLIC) != 0 || packageOf(link.name()).equals(packageOf(link.from()));
		if (!isInside && isOpen) return null;
		// Mixin makes those public, and lets them be loaded although nothing else in the package of mixins can be.
		MixinClass mixin = context.mixin(link.name());
		if (mixin != null && mixin.kind() == MixinClass.Kind.ACCESSOR) return null;
		return isInside ? "is in the package of the mixins, from which nothing can be loaded" : "isn't public";
	}

	private static String packageOf(String name) {
		return name.substring(0, name.lastIndexOf('/') + 1);
	}

	/**
	 * The first interface missing of those a mixin has by {@code @Implements}, or null. Mixin goes through them for each of its
	 * methods, and when it can't, it leaves the mixin out. Lists all it looks at, since what the mixin adds depends on them.
	 */
	static String missingSoft(CheckContext context, MixinClass mixin) {
		if (mixin.node().methods.isEmpty()) return null;
		Set<String> seen = new HashSet<>();
		Deque<String> open = new ArrayDeque<>();
		for (MixinClass.SoftInterface soft : mixin.softInterfaces()) {
			if (seen.add(soft.name())) open.add(soft.name());
		}
		while (!open.isEmpty()) {
			String name = open.poll();
			if (!name.startsWith("java/")) context.add(name, mixin.name(), List.of());
			ClassInfo info = context.world().get(name);
			if (info == null) return name;
			context.budget().spend(1L + info.interfaces().size());
			for (String above : info.ownInterfaces()) {
				if (seen.add(above)) open.add(above);
			}
		}
		return null;
	}
}
