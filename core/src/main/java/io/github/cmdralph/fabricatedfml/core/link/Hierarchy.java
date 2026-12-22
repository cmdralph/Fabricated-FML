package io.github.cmdralph.fabricatedfml.core.link;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex.ClassInfo;

/**
 * Everything a class extends and implements. Safe against cycles, and followed no further than {@link #LIMIT}: a made-up
 * chain of thousands of classes would otherwise cost memory with the square of its length, and each name asked for is
 * kept with the result of every mod that uses the class.
 *
 * @param chain      the class, its superclass and so on, as far as they are there
 * @param interfaces every superinterface of those, nearest first
 * @param missing    the first supertype that is not there (or lies past the limit), or {@code null} if the hierarchy is whole
 */
record Hierarchy(List<Type> chain, Map<String, ClassInfo> interfaces, String missing) {
	/** Superclasses, and interfaces, there or not: far past what real code has, which is a few dozen at most. */
	private static final int LIMIT = 1024;

	record Type(String name, ClassInfo info) {
	}

	static Hierarchy of(String name, ClassInfo info, Function<String, ClassInfo> world) {
		List<Type> chain = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		String missing = null;
		Type type = new Type(name, info);
		while (type != null && seen.add(type.name())) {
			chain.add(type);
			String superName = type.info().superName();
			ClassInfo next = superName == null || chain.size() == LIMIT ? null : world.apply(superName);
			if (next == null) missing = superName;
			type = next == null ? null : new Type(superName, next);
		}
		Map<String, ClassInfo> interfaces = new LinkedHashMap<>();
		Deque<String> queue = new ArrayDeque<>();
		for (Type each : chain) queue.addAll(each.info().interfaces());
		Set<String> asked = new HashSet<>();
		while (!queue.isEmpty()) {
			String next = queue.poll();
			if (!asked.add(next)) continue;
			if (asked.size() > LIMIT) {
				if (missing == null) missing = next;
				break;
			}
			ClassInfo found = world.apply(next);
			if (found == null) {
				if (missing == null) missing = next;
				continue;
			}
			interfaces.put(next, found);
			queue.addAll(found.interfaces());
		}
		return new Hierarchy(List.copyOf(chain), Collections.unmodifiableMap(interfaces), missing);
	}

	ClassInfo self() {
		return chain.get(0).info();
	}

	/** The superinterfaces declaring an instance method that no other of them declares more specifically. */
	List<Type> maximallySpecific(String nameAndDesc) {
		List<Type> declaring = new ArrayList<>();
		for (Map.Entry<String, ClassInfo> each : interfaces.entrySet()) {
			Integer access = each.getValue().methodAccess(nameAndDesc);
			if (access != null && (access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)) == 0) {
				declaring.add(new Type(each.getKey(), each.getValue()));
			}
		}
		if (declaring.size() < 2) return declaring;
		Set<String> above = new HashSet<>();
		Deque<String> queue = new ArrayDeque<>();
		for (Type type : declaring) queue.addAll(type.info().interfaces());
		while (!queue.isEmpty()) {
			String next = queue.poll();
			ClassInfo info = interfaces.get(next);
			if (info != null && above.add(next)) queue.addAll(info.interfaces());
		}
		// Interfaces that extend each other in a circle leave none, so keep them all then.
		List<Type> specific = declaring.stream().filter(type -> !above.contains(type.name())).toList();
		return specific.isEmpty() ? declaring : specific;
	}

	/** Whether the superclass chain holds {@code name}: the class itself or a superclass. */
	boolean extendsClass(String name) {
		for (Type type : chain) {
			if (type.name().equals(name)) return true;
		}
		return false;
	}
}
