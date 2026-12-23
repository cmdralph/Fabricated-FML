package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.tools.Jars;

/**
 * Lists the hooks that call a method of the platform's where the game's code called its own of the same name, by the game's
 * method. A mixin into that one is passed over then, unless the platform's calls it in the end.
 *
 * <p>Arguments: the file to write, the folders with the recipes of the members and of the hooks, the platform's jar, then the
 * game's jars.
 */
public final class MovedCalls {
	private final Function<String, byte[]> game;
	private final GamePatches patches;
	private final Function<String, byte[]> platform;
	private final Map<String, ClassNode> before = new HashMap<>();
	private final Map<String, ClassNode> after = new HashMap<>();

	/**
	 * @param files the recipe files by their paths in the runtime library
	 * @param game  the game's classes by name, as the platform's
	 */
	MovedCalls(Map<String, byte[]> files, Function<String, byte[]> game, Function<String, byte[]> platform) {
		this.game = game;
		this.platform = platform;
		patches = new GamePatches(files.keySet(), files::get, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
	}

	public static void main(String[] args) throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		read(Path.of(args[1]), ClassRecipes.MEMBERS, files);
		read(Path.of(args[2]), ClassRecipes.HOOKS, files);
		Map<String, byte[]> neoforge = Jars.read(List.of(Path.of(args[3])));
		Map<String, byte[]> minecraft = Jars.read(Stream.of(args).skip(4).map(Path::of).toList());
		Map<String, Set<String>> moved = new MovedCalls(files, name -> minecraft.get(name + ".class"), name -> neoforge.get(name + ".class")).find();
		Map<String, Object> json = new TreeMap<>();
		moved.forEach((method, hooks) -> json.put(method, List.copyOf(hooks)));
		Files.writeString(Path.of(args[0]), Json.write(json, true));
	}

	private static void read(Path folder, String prefix, Map<String, byte[]> files) throws IOException {
		List<Path> found;
		try (Stream<Path> all = Files.walk(folder)) {
			found = all.filter(file -> file.toString().endsWith(ClassRecipes.SUFFIX)).toList();
		}
		for (Path file : found) files.put(prefix + folder.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
	}

	/** By the game's method, as {@code class#name(args)ret}, the hooks that no longer call it, in the same form. */
	Map<String, Set<String>> find() throws IOException {
		Map<String, Set<String>> moved = new TreeMap<>();
		for (String type : patches.hooked()) {
			for (String hook : patches.hooks(type)) {
				Map<String, Integer> had = calls(before(type), hook);
				if (had == null) continue;
				Map<String, Integer> has = calls(after(type), hook);
				had.forEach((call, times) -> {
					if (has.getOrDefault(call, 0) >= times) return;
					String passed = passed(call, had, has);
					if (passed != null) moved.computeIfAbsent(passed, key -> new TreeSet<>()).add(type + "#" + hook);
				});
			}
		}
		return moved;
	}

	/** The game's method a hook calls less often than the game did, where it calls another of that name instead; or null. */
	private String passed(String call, Map<String, Integer> had, Map<String, Integer> has) {
		String owner = declaring(call.substring(0, call.indexOf('#')), call.substring(call.indexOf('#') + 1));
		if (owner == null) return null;
		String method = owner + call.substring(call.indexOf('#'));
		String named = call.substring(call.indexOf('#') + 1, call.indexOf('(') + 1);
		for (Map.Entry<String, Integer> other : has.entrySet()) {
			String key = other.getKey().substring(other.getKey().indexOf('#') + 1);
			if (!key.startsWith(named) || other.getValue() <= had.getOrDefault(other.getKey(), 0)) continue;
			String type = other.getKey().substring(0, other.getKey().indexOf('#'));
			// One the game has too is the game's own choice between two of its methods.
			if (before(type) == null || declaring(type, key) != null || !related(type, owner)) continue;
			if (!leadsTo(type, key, method)) return method;
		}
		return null;
	}

	/** The class of the game's that a method called through this one is in, or null. */
	private String declaring(String type, String method) {
		Deque<String> waiting = new ArrayDeque<>(List.of(type));
		while (!waiting.isEmpty()) {
			ClassNode node = before(waiting.poll());
			if (node == null) continue;
			if (find(node, method) != null) return node.name;
			if (node.superName != null) waiting.add(node.superName);
			waiting.addAll(node.interfaces);
		}
		return null;
	}

	private boolean related(String one, String other) {
		return supertypes(one).contains(other) || supertypes(other).contains(one);
	}

	private Set<String> supertypes(String type) {
		Set<String> found = new HashSet<>();
		Deque<String> waiting = new ArrayDeque<>(List.of(type));
		while (!waiting.isEmpty()) {
			String name = waiting.poll();
			if (name == null || !found.add(name)) continue;
			ClassNode node = any(name);
			if (node == null) continue;
			if (node.superName != null) waiting.add(node.superName);
			waiting.addAll(node.interfaces);
		}
		return found;
	}

	/** Whether a method calls another in the end, through others of its name. */
	private boolean leadsTo(String type, String method, String wanted) {
		String named = method.substring(0, method.indexOf('(') + 1);
		Set<String> seen = new HashSet<>();
		Deque<String> waiting = new ArrayDeque<>(List.of(type + "#" + method));
		while (!waiting.isEmpty()) {
			String one = waiting.poll();
			if (!seen.add(one)) continue;
			String key = one.substring(one.indexOf('#') + 1);
			for (String owner : supertypes(one.substring(0, one.indexOf('#')))) {
				if ((owner + "#" + key).equals(wanted)) return true;
				Map<String, Integer> calls = any(owner) == null ? null : calls(any(owner), key);
				if (calls == null) continue;
				for (String call : calls.keySet()) {
					if (call.startsWith(named, call.indexOf('#') + 1)) waiting.add(call);
				}
			}
		}
		return false;
	}

	/** How often a method and the lambdas it makes call each other method, or null where the class has no such method. */
	static Map<String, Integer> calls(ClassNode node, String method) {
		if (node == null || find(node, method) == null) return null;
		Map<String, Integer> calls = new TreeMap<>();
		Set<String> seen = new HashSet<>();
		Deque<String> waiting = new ArrayDeque<>(List.of(method));
		while (!waiting.isEmpty()) {
			String one = waiting.poll();
			MethodNode code = seen.add(one) ? find(node, one) : null;
			if (code == null) continue;
			for (String call : calls(code)) {
				String key = call.substring(call.indexOf('#') + 1);
				MethodNode own = call.startsWith(node.name + "#") ? find(node, key) : null;
				if (own != null && (own.access & Opcodes.ACC_SYNTHETIC) != 0) waiting.add(key);
				else calls.merge(call, 1, Integer::sum);
			}
		}
		return calls;
	}

	/** The methods that the code calls or makes lambdas of, as {@code class#name(args)ret}. */
	static List<String> calls(MethodNode method) {
		List<String> calls = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) calls.add(call.owner + "#" + call.name + call.desc);
			if (!(insn instanceof InvokeDynamicInsnNode dynamic)) continue;
			for (Object argument : dynamic.bsmArgs) {
				if (argument instanceof Handle handle && handle.getDesc().startsWith("(")) {
					calls.add(handle.getOwner() + "#" + handle.getName() + handle.getDesc());
				}
			}
		}
		return calls;
	}

	private static MethodNode find(ClassNode node, String method) {
		return node.methods.stream().filter(one -> method.startsWith(one.name) && method.equals(one.name + one.desc)).findFirst().orElse(null);
	}

	private ClassNode before(String type) {
		return before.computeIfAbsent(type, name -> node(game.apply(name)));
	}

	/** A class as the platform has it, its own or the game's. */
	private ClassNode any(String type) {
		return after(type) != null ? after(type) : node(platform.apply(type));
	}

	private ClassNode after(String type) {
		return after.computeIfAbsent(type, name -> {
			byte[] data = game.apply(name);
			try {
				return data == null ? null : node(patches.patch(name, data, method -> true).bytes());
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
		});
	}

	static ClassNode node(byte[] data) {
		if (data == null) return null;
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
		return node;
	}
}
