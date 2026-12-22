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
import java.util.stream.Stream;

import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex.ClassInfo;

/**
 * Everything a class extends and implements. Safe against cycles, and followed no further than {@link #LIMIT}: a made-up
 * chain of thousands of classes would otherwise cost memory with the square of its length, and each name asked for is
 * kept with the result of every mod that uses the class.
 *
 * @param chain      the class, its superclass and so on, as far as they are there
 * @param interfaces every superinterface of those that is there, nearest first; without those only mixins give, but for
 *                   {@link #widened}
 * @param missing    the first supertype that is not there, or {@code null}. An interface that a mixin gives doesn't count: the
 *                   mixin may be left out, and if not, that is a fault of the mod that brings it
 * @param isCut      whether there is more than was followed or looked into
 */
record Hierarchy(List<Type> chain, Map<String, ClassInfo> interfaces, String missing, boolean isCut) {
	/** Superclasses, and interfaces, there or not: far past what real code has, which is a few dozen at most. */
	private static final int LIMIT = 1024;

	record Type(String name, ClassInfo info) {
	}

	static Hierarchy of(String name, ClassInfo info, Function<String, ClassInfo> world) {
		List<Type> chain = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		String missing = null;
		boolean isCut = false;
		Type type = new Type(name, info);
		while (type != null && seen.add(type.name())) {
			chain.add(type);
			String superName = type.info().superName();
			type = null;
			if (superName == null) continue;
			if (chain.size() == LIMIT) {
				isCut = true;
				continue;
			}
			ClassInfo next = world.apply(superName);
			if (next == null) missing = superName;
			else type = new Type(superName, next);
		}
		Map<String, ClassInfo> interfaces = new LinkedHashMap<>();
		Search search = new Search();
		for (Type each : chain) search.lookFor(each.info().ownInterfaces());
		for (String next = search.next(); next != null; next = search.next()) {
			ClassInfo found = world.apply(next);
			if (found == null) {
				if (missing == null) missing = next;
				continue;
			}
			interfaces.put(next, found);
			search.lookFor(found.ownInterfaces());
		}
		isCut |= search.isCut || chain.stream().anyMatch(each -> each.info().isPartial()) || interfaces.values().stream().anyMatch(ClassInfo::isPartial);
		return new Hierarchy(List.copyOf(chain), Collections.unmodifiableMap(interfaces), missing, isCut);
	}

	/** This with the interfaces that only mixins give to its types; itself where there are none. */
	Hierarchy widened(ClassIndex world) {
		List<ClassInfo> types = Stream.concat(chain.stream().map(Type::info), interfaces.values().stream()).toList();
		if (types.stream().allMatch(type -> type.added().isEmpty())) return this;
		Set<String> known = new HashSet<>(interfaces.keySet());
		chain.forEach(type -> known.add(type.name()));
		ClassIndex.Given given = world.given(types, known);
		if (given.interfaces().isEmpty() && !given.isCut()) return this;
		Map<String, ClassInfo> all = new LinkedHashMap<>(interfaces);
		all.putAll(given.interfaces());
		return new Hierarchy(chain, Collections.unmodifiableMap(all), missing,
				isCut || given.isCut() || given.interfaces().values().stream().anyMatch(ClassInfo::isPartial));
	}

	/** The names still to look up, each once. */
	private static final class Search {
		private final Set<String> known = new HashSet<>();
		private final Deque<String> open = new ArrayDeque<>();
		private boolean isCut;

		void lookFor(List<String> names) {
			for (String name : names) {
				if (known.contains(name)) continue;
				if (known.size() == LIMIT) {
					isCut = true;
					return;
				}
				known.add(name);
				open.add(name);
			}
		}

		String next() {
			return open.poll();
		}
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
