package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.mixin.ChangedCalls;
import io.github.cmdralph.fabricatedfml.tools.NestedClasses;

/** Finds the calls in the game's methods that the platform gives other arguments. */
final class PlatformCalls {
	private PlatformCalls() {
	}

	/**
	 * Only where one call has gone and one of its name is there instead, as often, and the calls that both versions make once
	 * come before and after it alike: then each is in the place of the game's.
	 *
	 * @param game the game's classes by their paths, as the platform's
	 */
	static ChangedCalls changed(Map<String, byte[]> game, Map<String, byte[]> patched) {
		Map<String, Map<String, String>> methods = new TreeMap<>();
		game.forEach((path, vanilla) -> {
			byte[] after = patched.get(path);
			// The numbers of nameless classes shift where the platform adds one.
			if (after == null || !path.endsWith(".class") || Arrays.equals(vanilla, after)
					|| NestedClasses.isNumbered(path.substring(0, path.length() - ".class".length()))) return;
			ClassNode platforms = MovedCalls.node(after);
			for (MethodNode before : MovedCalls.node(vanilla).methods) {
				for (MethodNode method : platforms.methods) {
					if (!method.name.equals(before.name) || !method.desc.equals(before.desc)) continue;
					Map<String, String> changed = pairs(calls(before), calls(method));
					if (!changed.isEmpty()) methods.put(platforms.name + "#" + method.name + method.desc, changed);
				}
			}
		});
		return new ChangedCalls(methods);
	}

	private static Map<String, String> pairs(List<String> before, List<String> after) {
		Map<String, List<String>> gone = without(before, after);
		Map<String, List<String>> come = without(after, before);
		Set<String> landmarks = once(before);
		landmarks.retainAll(once(after));
		Map<String, String> changed = new TreeMap<>();
		if (landmarks.isEmpty()) return changed;
		come.forEach((named, calls) -> {
			List<String> games = gone.getOrDefault(named, List.of());
			if (calls.size() != 1 || games.size() != 1) return;
			if (passed(before, games.get(0), landmarks).equals(passed(after, calls.get(0), landmarks))) changed.put(calls.get(0), games.get(0));
		});
		return changed;
	}

	/** Which landmarks come before a call, each time it is made. */
	private static List<Set<String>> passed(List<String> calls, String call, Set<String> landmarks) {
		List<Set<String>> passed = new ArrayList<>();
		Set<String> so = new HashSet<>();
		for (String one : calls) {
			if (one.equals(call)) passed.add(Set.copyOf(so));
			else if (landmarks.contains(one)) so.add(one);
		}
		return passed;
	}

	private static Set<String> once(List<String> calls) {
		Set<String> once = new HashSet<>(calls);
		Set<String> seen = new HashSet<>();
		for (String call : calls) {
			if (!seen.add(call)) once.remove(call);
		}
		return once;
	}

	/** The calls that the others don't have, by class and name. */
	private static Map<String, List<String>> without(List<String> calls, List<String> others) {
		Set<String> theirs = Set.copyOf(others);
		return calls.stream().distinct().filter(call -> !theirs.contains(call)).collect(Collectors.groupingBy(call -> call.substring(0, call.indexOf('('))));
	}

	/** The calls of a method in the order of its code, written {@code Lclass;name(arguments)result}. */
	private static List<String> calls(MethodNode method) {
		List<String> calls = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			// The compiler numbers the ways to an outer class's private members, so the same number may be another one.
			if (insn instanceof MethodInsnNode call && !call.name.startsWith("access$")) calls.add("L" + call.owner + ";" + call.name + call.desc);
		}
		return calls;
	}
}
