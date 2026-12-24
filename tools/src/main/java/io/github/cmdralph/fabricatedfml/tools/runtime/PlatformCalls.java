package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.util.Arrays;
import java.util.HashMap;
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
	 * Only where one call has gone and one of its name is there instead, as often: then each is in the place of the game's.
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

	private static Map<String, String> pairs(Map<String, Integer> before, Map<String, Integer> after) {
		Map<String, List<String>> gone = without(before, after.keySet());
		Map<String, List<String>> come = without(after, before.keySet());
		Map<String, String> changed = new TreeMap<>();
		come.forEach((named, calls) -> {
			List<String> games = gone.getOrDefault(named, List.of());
			if (calls.size() == 1 && games.size() == 1 && after.get(calls.get(0)).equals(before.get(games.get(0)))) changed.put(calls.get(0), games.get(0));
		});
		return changed;
	}

	/** The calls that the others don't have, by class and name. */
	private static Map<String, List<String>> without(Map<String, Integer> calls, Set<String> others) {
		return calls.keySet().stream().filter(call -> !others.contains(call)).collect(Collectors.groupingBy(call -> call.substring(0, call.indexOf('('))));
	}

	/** How often a method makes each call, written {@code Lclass;name(arguments)result}. */
	private static Map<String, Integer> calls(MethodNode method) {
		Map<String, Integer> calls = new HashMap<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) calls.merge("L" + call.owner + ";" + call.name + call.desc, 1, Integer::sum);
		}
		return calls;
	}
}
