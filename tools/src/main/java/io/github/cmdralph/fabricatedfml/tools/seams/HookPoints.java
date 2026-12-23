package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.tools.NestedClasses;

/** The hook points of the game, method by method. */
final class HookPoints {
	private HookPoints() {
	}

	/** The points of each patched method of vanilla's that has any, sorted. */
	static List<List<HookPoint>> find(Game game, Walk walk) {
		List<List<HookPoint>> methods = new ArrayList<>();
		for (String path : new TreeMap<>(game.patched).keySet()) {
			if (!path.endsWith(".class") || !game.vanilla.containsKey(path)) continue;
			String name = path.substring(0, path.length() - 6);
			ClassNode node = game.after.readNode(name);
			ClassIndex.ClassInfo before = game.vanillaClass(name);
			if (node == null || before == null || NestedClasses.isSwitchMap(game.patched.get(path))) continue;
			List<MethodNode> sorted = node.methods.stream()
					.filter(method -> isVanillas(game, before, name, method))
					.sorted((a, b) -> (a.name + a.desc).compareTo(b.name + b.desc)).toList();
			for (MethodNode method : sorted) {
				List<HookPoint> points = points(game, walk, node, method);
				if (!points.isEmpty()) methods.add(points);
			}
		}
		return methods;
	}

	/** The points of one method of the patched game. */
	static List<HookPoint> of(Game game, Walk walk, String owner, MethodNode method) {
		return points(game, walk, game.after.readNode(owner), method);
	}

	/** Whether a method is vanilla's, or one the patches add in the place of one the class inherits from vanilla. */
	private static boolean isVanillas(Game game, ClassIndex.ClassInfo before, String owner, MethodNode method) {
		if ((method.access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) != 0) return false;
		String signature = method.name + method.desc;
		if (before.methodAccess(signature) != null) return true;
		return (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0 && !method.name.startsWith("<")
				&& game.vanillaHasMethod(owner, signature);
	}

	private static List<HookPoint> points(Game game, Walk walk, ClassNode node, MethodNode method) {
		Map<String, Ref> hooks = new TreeMap<>();
		for (Ref ref : Refs.of(node, method, game::addedAnonymous)) {
			if (game.leadsToPlatform(ref)) hooks.putIfAbsent(game.canonical(ref).toString(), game.canonical(ref));
		}
		return hooks.values().stream()
				.map(hook -> new HookPoint(node.name, method.name + method.desc, hook, new LinkedHashMap<>(walk.from(hook))))
				.toList();
	}
}
