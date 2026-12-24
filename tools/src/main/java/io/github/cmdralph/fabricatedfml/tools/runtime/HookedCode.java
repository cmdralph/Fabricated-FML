package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;

/**
 * What the platform's code is in one side's game with all hooks: each hooked and each added method with the synthetic ones it
 * brings, beside the game's own version of it, what a hooked one is without its hook, and the fields that are added. The
 * game's other methods are as Mojang made them, and name nothing of the platform's.
 */
final class HookedCode {
	/**
	 * @param type   the class
	 * @param key    the hooked or added method, as {@code name(args)ret}
	 * @param isHook a hook, which the game may have or not, and not a method that is always added
	 * @param code   the method as patched, then the synthetic ones it brings
	 * @param games  the game's own version of the same, empty where it has no such method
	 */
	record Unit(String type, String key, boolean isHook, List<MethodNode> code, List<MethodNode> games) {
		String place() {
			return type + "#" + key;
		}
	}

	private final ClassFiles game;
	private final ClassFiles library;
	private final List<Unit> units = new ArrayList<>();
	/** The added fields, each as {@code class.name:desc}, that nothing but code gives a value. */
	private final Set<String> fields = new LinkedHashSet<>();
	/** Those of {@link #fields} that are static. */
	private final Set<String> statics = new LinkedHashSet<>();
	/** By class, the constructors that the game has, as {@code class#<init>(args)V}. */
	private final Map<String, Set<String>> constructors = new HashMap<>();
	/** By class and method, those that the platform adds: the game has none with that name and descriptor. */
	private final Set<String> added = new TreeSet<>();
	/** Classes as the game has them in the end, without their code. */
	private final Map<String, ClassNode> headers = new HashMap<>();
	private final List<EmptiedFields.Emptied> emptied = new ArrayList<>();
	private final Set<String> unchecked = new TreeSet<>();

	private HookedCode(ClassFiles game, ClassFiles library) {
		this.game = game;
		this.library = library;
	}

	static HookedCode of(ClassFiles game, ClassFiles library, GamePatches patches) throws IOException {
		HookedCode code = new HookedCode(game, library);
		Set<String> types = new TreeSet<>(patches.hooked());
		for (String path : library.paths()) {
			if (path.startsWith(ClassRecipes.MEMBERS) && path.endsWith(ClassRecipes.SUFFIX)) {
				types.add(path.substring(ClassRecipes.MEMBERS.length(), path.length() - ClassRecipes.SUFFIX.length()));
			}
		}
		for (String type : types) {
			byte[] data = game.read(type);
			// A class that only the other side has is never loaded here.
			if (data != null) code.read(type, data, patches);
		}
		return code;
	}

	private void read(String type, byte[] data, GamePatches patches) throws IOException {
		GamePatches.Patched patched = patches.patch(type, data, method -> true);
		if (patched.failure() != null) unchecked.add(type + ": not patched: " + patched.failure());
		patched.refused().forEach((method, why) -> unchecked.add(type + "#" + method + ": the hook is refused: " + why));
		ClassNode before = node(data);
		ClassNode after = node(patched.bytes());
		headers.put(type, after);
		Map<String, MethodNode> games = methods(before);
		Map<String, MethodNode> all = methods(after);
		for (String key : all.keySet()) {
			if (!games.containsKey(key)) added.add(type + "#" + key);
		}
		for (String key : games.keySet()) {
			if (key.startsWith("<init>")) constructors.computeIfAbsent(type, one -> new TreeSet<>()).add(type + "#" + key);
		}
		Set<String> had = new LinkedHashSet<>();
		for (FieldNode field : before.fields) had.add(field.name + ":" + field.desc);
		for (FieldNode field : after.fields) {
			// A constant has its value without any code.
			if (had.contains(field.name + ":" + field.desc) || field.value != null) continue;
			fields.add(type + "." + field.name + ":" + field.desc);
			if ((field.access & Opcodes.ACC_STATIC) != 0) statics.add(type + "." + field.name + ":" + field.desc);
		}
		Set<String> hooks = new TreeSet<>(patches.hooks(type));
		hooks.removeAll(patched.refused().keySet());
		emptied.addAll(EmptiedFields.of(before, after, hooks));
		byte[] members = library.file(ClassRecipes.MEMBERS + type + ClassRecipes.SUFFIX);
		Set<String> always = members == null ? Set.of() : ClassRecipes.read(members).methods();
		Set<String> roots = new TreeSet<>(hooks);
		roots.addAll(always);
		for (String root : roots) {
			if (!all.containsKey(root)) continue;
			units.add(new Unit(type, root, hooks.contains(root), brought(type, root, all, roots), brought(type, root, games, roots)));
		}
		Set<String> replaced = new TreeSet<>(always);
		replaced.retainAll(hooks);
		if (replaced.isEmpty()) return;
		// These have two versions: the hook, and what is there without it, as the game's constructor that fills the added fields.
		Map<String, MethodNode> unhooked = methods(node(patches.patch(type, data, method -> false).bytes()));
		for (String root : replaced) {
			units.add(new Unit(type, root, false, brought(type, root, unhooked, roots), brought(type, root, games, roots)));
		}
	}

	/** A method with the synthetic ones it calls or names that are no hook or addition of their own, and theirs. */
	private static List<MethodNode> brought(String type, String root, Map<String, MethodNode> methods, Set<String> roots) {
		List<MethodNode> found = new ArrayList<>();
		Set<String> seen = new LinkedHashSet<>(List.of(root));
		Deque<String> waiting = new ArrayDeque<>(seen);
		while (!waiting.isEmpty()) {
			MethodNode method = methods.get(waiting.poll());
			if (method == null) continue;
			found.add(method);
			for (Handle call : calls(method)) {
				String key = call.getName() + call.getDesc();
				MethodNode target = call.getOwner().equals(type) ? methods.get(key) : null;
				boolean isPart = target != null && (target.access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) == Opcodes.ACC_SYNTHETIC;
				if (isPart && !roots.contains(key) && seen.add(key)) waiting.add(key);
			}
		}
		return found;
	}

	/** The methods that a method calls or makes a reference to, each as a handle whose tag says nothing. */
	static List<Handle> calls(MethodNode method) {
		List<Handle> calls = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) {
				calls.add(new Handle(call.getOpcode() == Opcodes.INVOKESTATIC ? Opcodes.H_INVOKESTATIC
						: call.getOpcode() == Opcodes.INVOKESPECIAL ? Opcodes.H_INVOKESPECIAL : Opcodes.H_INVOKEVIRTUAL, call.owner, call.name, call.desc,
						call.itf));
			} else {
				for (Object constant : constants(insn)) {
					if (constant instanceof Handle handle && handle.getDesc().startsWith("(")) calls.add(handle);
				}
			}
		}
		return calls;
	}

	/** What an instruction loads from the constant pool besides what its opcode names. */
	static Collection<Object> constants(AbstractInsnNode insn) {
		if (insn instanceof LdcInsnNode load) return List.of(load.cst);
		if (!(insn instanceof InvokeDynamicInsnNode dynamic)) return List.of();
		List<Object> constants = new ArrayList<>(List.of(dynamic.bsm));
		constants.addAll(List.of(dynamic.bsmArgs));
		return constants;
	}

	static Map<String, MethodNode> methods(ClassNode node) {
		Map<String, MethodNode> methods = new LinkedHashMap<>();
		for (MethodNode method : node.methods) methods.put(method.name + method.desc, method);
		return methods;
	}

	static ClassNode node(byte[] data) {
		ClassNode node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.SKIP_FRAMES);
		return node;
	}

	List<Unit> units() {
		return units;
	}

	Set<String> fields() {
		return fields;
	}

	List<EmptiedFields.Emptied> emptied() {
		return emptied;
	}

	boolean isStatic(String field) {
		return statics.contains(field);
	}

	/** Whether a constructor that the game has stays its own when these hooks are there. */
	boolean keepsConstructor(String type, Set<String> hooks) {
		return !hooks.containsAll(constructors.getOrDefault(type, Set.of()));
	}

	boolean isAdded(String type, String key) {
		return added.contains(type + "#" + key);
	}

	/** What couldn't be judged. */
	Set<String> unchecked() {
		return unchecked;
	}

	/**
	 * The added field that an instruction means, which may name a class below the one that has it.
	 *
	 * @return it as in {@link #fields}, or null where it is none of them
	 */
	String resolve(String owner, String name, String desc) throws IOException {
		Deque<String> waiting = new ArrayDeque<>(List.of(owner));
		while (!waiting.isEmpty()) {
			String type = waiting.poll();
			ClassNode node = header(type);
			if (node == null) continue;
			if (node.fields.stream().anyMatch(field -> field.name.equals(name) && field.desc.equals(desc))) {
				String field = type + "." + name + ":" + desc;
				return fields.contains(field) ? field : null;
			}
			// As Java looks: the interfaces first, then the superclass.
			waiting.addAll(node.interfaces);
			if (node.superName != null) waiting.add(node.superName);
		}
		return null;
	}

	/** A class and all above it, the game's as they end up: itself first. */
	Set<String> types(String type) throws IOException {
		Set<String> types = new LinkedHashSet<>();
		Deque<String> waiting = new ArrayDeque<>(List.of(type));
		while (!waiting.isEmpty()) {
			String next = waiting.poll();
			ClassNode node = types.add(next) ? header(next) : null;
			if (node == null) continue;
			waiting.addAll(node.interfaces);
			if (node.superName != null) waiting.add(node.superName);
		}
		return types;
	}

	/** Whether a class has a method of its own with this name and descriptor. */
	boolean declares(String type, String key) throws IOException {
		ClassNode node = header(type);
		return node != null && node.methods.stream().anyMatch(method -> key.equals(method.name + method.desc));
	}

	/** Whether the game, as Mojang made it, has the method: the game may call it by itself. */
	boolean isGames(String type, String key) throws IOException {
		return game.contains(type) && declares(type, key) && !isAdded(type, key);
	}

	private ClassNode header(String type) throws IOException {
		ClassNode node = headers.get(type);
		if (node != null) return node;
		byte[] data = game.read(type);
		if (data == null) data = library.read(type);
		if (data == null) return null;
		node = new ClassNode();
		new ClassReader(data).accept(node, ClassReader.SKIP_CODE);
		headers.put(type, node);
		return node;
	}
}
