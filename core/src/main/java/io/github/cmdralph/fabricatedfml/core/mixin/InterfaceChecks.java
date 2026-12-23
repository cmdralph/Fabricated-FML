package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex.ClassInfo;

/** The interfaces mixins give their targets. Mixin hardly looks at them; the JVM does, and loads no class with one that doesn't fit. */
final class InterfaceChecks {
	/** In place of the methods of an interface that is too large to look into. */
	private static final String UNKNOWN = "";

	private InterfaceChecks() {
	}

	/** @param from the class or interface that has it */
	private record Link(String from, String name) {
	}

	/** Reports the first interface that keeps the target from loading: one of the mixin's, or one that those extend. */
	static void check(CheckContext context, MixinClass mixin, String target) {
		// An accessor is itself the interface the target gets, and has the others.
		String first = mixin.kind() == MixinClass.Kind.ACCESSOR ? mixin.name() : target;
		Set<String> seen = new HashSet<>();
		Deque<Link> open = new ArrayDeque<>();
		for (String name : mixin.interfaces(target)) open.add(new Link(first, name));
		while (!open.isEmpty()) {
			Link link = open.poll();
			context.budget().spend(1);
			ClassInfo info = context.world().get(link.name());
			String problem = link.name().equals(target) ? "is the class itself" : problem(context, link, info);
			if (problem != null) {
				String has = link.from().equals(first) ? "the mixin gives it the interface " : link.from() + ", which the mixin gives it, extends ";
				context.findings().addForJvm(mixin.name(), target, has + link.name() + ", which " + problem);
				return;
			}
			if (!seen.add(link.name())) continue;
			context.budget().spend(info.interfaces().size());
			for (String name : info.ownInterfaces()) open.add(new Link(link.name(), name));
		}
	}

	/** The JVM looks at each link by itself, however often there is one to the same interface. */
	private static String problem(CheckContext context, Link link, ClassInfo info) {
		if (info == null) return "isn't there";
		if ((info.access() & Opcodes.ACC_INTERFACE) == 0) return "is no interface";
		if (info.permittedSubclasses() != null && !info.permittedSubclasses().contains(link.from())) return "is sealed and doesn't permit it";
		boolean isInside = context.isInMixinPackage(link.name());
		boolean isOpen = (info.access() & Opcodes.ACC_PUBLIC) != 0 || packageOf(link.name()).equals(packageOf(link.from()));
		if (!isInside && isOpen) return null;
		// Mixin makes those public, and lets them be loaded although nothing else in the package of mixins can be.
		MixinClass mixin = context.isListed(link.name()) ? context.mixin(link.name()) : null;
		if (mixin != null && mixin.kind() == MixinClass.Kind.ACCESSOR) return null;
		return isInside ? "is in the package of the mixins, from which nothing can be loaded" : "isn't public";
	}

	static String packageOf(String name) {
		return name.substring(0, name.lastIndexOf('/') + 1);
	}

	/** @param isLeftOut whether Mixin only logs it and goes on without the mixin; it is an {@code InvalidMixinException} for each target otherwise */
	record SoftProblem(boolean isLeftOut, String text) {
	}

	/**
	 * What is wrong with what a mixin has by {@code @Implements}, or null. Mixin goes through these interfaces for each of the
	 * mixin's methods, and takes the prefix off those that an interface has: off handlers only when it applies the mixin. Lists
	 * all it looks at, since what the mixin adds depends on them.
	 */
	static SoftProblem softProblem(CheckContext context, MixinClass mixin) {
		List<MixinClass.SoftInterface> all = mixin.softInterfaces();
		for (MixinClass.SoftInterface soft : all) {
			String prefix = soft.prefix();
			if (prefix.length() < 2 || !prefix.endsWith("$")) return new SoftProblem(true, "the prefix \"" + prefix + "\" for " + soft.name() + " has to be a name with $ at its end");
		}
		if (mixin.node().methods.isEmpty()) return null;
		List<Set<String>> methods = new ArrayList<>();
		for (MixinClass.SoftInterface soft : all) {
			Set<String> found = new HashSet<>();
			String missing = collect(context, mixin, soft.name(), found);
			if (missing != null) return new SoftProblem(true, missing + " isn't there");
			methods.add(found);
		}
		String handler = null;
		for (MethodNode method : mixin.node().methods) {
			context.budget().spend(1L + all.size());
			String problem = misnamed(method, all, methods);
			if (problem == null) continue;
			if (InjectorType.annotation(method) == null) return new SoftProblem(true, problem);
			if (handler == null) handler = problem;
		}
		return handler == null ? null : new SoftProblem(false, handler);
	}

	private static String misnamed(MethodNode method, List<MixinClass.SoftInterface> all, List<Set<String>> methods) {
		String name = method.name;
		for (int i = 0; i < all.size(); i++) {
			String prefix = all.get(i).prefix();
			if (!name.startsWith(prefix) || methods.get(i).contains(UNKNOWN)) continue;
			name = name.substring(prefix.length());
			if (!methods.get(i).contains(name + method.desc)) return all.get(i).name() + " has no method " + name + method.desc;
			if ((method.access & Opcodes.ACC_PUBLIC) == 0) return "its method " + method.name + " isn't public";
		}
		return null;
	}

	/** @return the first interface that isn't there, or null */
	private static String collect(CheckContext context, MixinClass mixin, String soft, Set<String> methods) {
		Set<String> seen = new HashSet<>(List.of(soft));
		Deque<String> open = new ArrayDeque<>(seen);
		while (!open.isEmpty()) {
			String name = open.poll();
			if (!name.startsWith("java/")) context.add(name, mixin.name(), List.of());
			ClassInfo info = context.world().get(name);
			if (info == null) return name;
			context.budget().spend(1L + info.interfaces().size() + info.methods().size());
			if (info.isPartial()) methods.add(UNKNOWN);
			info.methods().keySet().stream().filter(method -> !info.added().contains(method)).forEach(methods::add);
			for (String above : info.ownInterfaces()) {
				if (seen.add(above)) open.add(above);
			}
		}
		return null;
	}
}
