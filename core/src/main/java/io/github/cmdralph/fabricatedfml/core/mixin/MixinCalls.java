package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Which of some methods, that nothing of the game's calls any more, a mod's mixins call all the same: by the class's name, by
 * their own where they go into the class and so stand for it, such as through a {@code @Shadow}, and by an {@code @Invoker},
 * which others call. A call counts where the code that makes it runs without those methods: what only one of them runs, such
 * as a handler that goes into it or an overwrite of it, can't be what runs it.
 *
 * <p>Methods are {@code class#name(args)ret} here. The code of a mixin runs in the methods its injectors go into, or is the
 * method that it puts into its target.
 */
final class MixinCalls {
	/** Where code runs whatever the game calls. */
	private static final String ANYWAY = "";

	private final Set<String> dead;
	private final Budget budget;
	/** By target that was looked at, the methods each handler goes into, the handler as {@code mixin name(args)ret}. */
	private final Map<String, Map<String, Set<String>>> handlers = new HashMap<>();
	/** The methods called, by the method whose running calls them. */
	private final Map<String, Set<String>> calls = new HashMap<>();
	/** The private methods that mixins put into their targets. One that a mixin calls runs where that call does. */
	private final Set<String> own = new HashSet<>();
	private final Set<String> called = new HashSet<>();

	/** @param looks what the mixins make of the classes of the dead methods, by class */
	MixinCalls(Set<String> dead, Map<String, MixinProbe.Look> looks, Budget budget) {
		this.dead = dead;
		this.budget = budget;
		looks.forEach((type, look) -> {
			Map<String, Set<String>> into = new HashMap<>();
			for (MixinProbe.Key key : look.points().keySet()) {
				budget.spend(1);
				if (key.method().isEmpty()) continue;
				into.computeIfAbsent(key.mixin() + " " + key.handler(), handler -> new HashSet<>()).add(type + "#" + key.method());
			}
			handlers.put(type, into);
		});
	}

	void add(MixinClass mixin) {
		for (String target : mixin.targets()) add(mixin, target);
	}

	/** @return those of the dead methods that code which runs without them calls, directly or through one another */
	Set<String> running() {
		Deque<String> waiting = new ArrayDeque<>();
		for (String place : calls.keySet()) {
			if (!dead.contains(place) && !(own.contains(place) && called.contains(place))) waiting.add(place);
		}
		Set<String> reached = new HashSet<>();
		Set<String> running = new HashSet<>();
		while (!waiting.isEmpty()) {
			String place = waiting.poll();
			if (!reached.add(place)) continue;
			for (String callee : calls.getOrDefault(place, Set.of())) {
				if (dead.contains(callee)) running.add(callee);
				waiting.add(callee);
			}
		}
		return running;
	}

	private void add(MixinClass mixin, String target) {
		Map<String, String> names = names(mixin, target);
		for (MethodNode method : mixin.node().methods) {
			budget.spend(1L + method.instructions.size());
			String invoked = AccessorCheck.invoked(mixin, method, target, budget);
			if (invoked != null) add(ANYWAY, target + "#" + invoked);
			if (method.instructions.size() == 0) continue;
			Set<String> places = places(mixin, method, target, names);
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof MethodInsnNode call) {
					add(mixin, target, names, places, call.owner, call.name, call.desc);
				} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
					for (Object argument : dynamic.bsmArgs) {
						if (argument instanceof Handle handle && handle.getDesc().startsWith("(")) {
							add(mixin, target, names, places, handle.getOwner(), handle.getName(), handle.getDesc());
						}
					}
				}
			}
		}
	}

	/** The methods of a target in whose running a method of the mixin runs. */
	private Set<String> places(MixinClass mixin, MethodNode method, String target, Map<String, String> names) {
		String key = method.name + method.desc;
		if (InjectorType.annotation(method) != null) {
			Map<String, Set<String>> into = handlers.get(target);
			// A class that wasn't looked at has no dead method.
			return into == null ? Set.of(ANYWAY) : into.getOrDefault(mixin.name() + " " + key, Set.of());
		}
		// Constructors and the static initializer go into the target's.
		if (method.name.startsWith("<")) return Set.of(ANYWAY);
		String place = target + "#" + names.get(key);
		if ((method.access & Opcodes.ACC_PRIVATE) != 0 && Annotations.mixin(method, "Overwrite") == null) own.add(place);
		return Set.of(place);
	}

	private void add(MixinClass mixin, String target, Map<String, String> names, Set<String> places, String owner, String name, String desc) {
		String callee;
		if (owner.equals(mixin.name())) {
			String written = names.get(name + desc);
			callee = target + "#" + (written != null ? written : name + mixin.retypeMethod(desc, target, budget));
		} else {
			callee = owner + "#" + name + desc;
		}
		for (String place : places) add(place, callee);
	}

	private void add(String place, String callee) {
		budget.spend(1);
		calls.computeIfAbsent(place, key -> new HashSet<>()).add(callee);
		if (!callee.equals(place)) called.add(callee);
	}

	/** What each method of the mixin is in the target, as {@code name(args)ret}, by what it is in the mixin. */
	private Map<String, String> names(MixinClass mixin, String target) {
		Map<String, String> names = new HashMap<>();
		List<MixinClass.SoftInterface> soft = mixin.softInterfaces();
		for (MethodNode method : mixin.node().methods) {
			budget.spend(1L + soft.size());
			AnnotationNode shadow = Annotations.mixin(method, "Shadow");
			String name;
			if (shadow == null) {
				name = Additions.entry(mixin, soft, method, target, budget);
			} else {
				String prefix = Annotations.string(shadow, "prefix", "shadow$");
				String own = method.name.startsWith(prefix) ? method.name.substring(prefix.length()) : method.name;
				name = own + mixin.retypeMethod(method.desc, target, budget);
			}
			names.put(method.name + method.desc, name);
		}
		return names;
	}
}
