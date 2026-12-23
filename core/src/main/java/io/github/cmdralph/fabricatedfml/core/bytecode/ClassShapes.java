package io.github.cmdralph.fabricatedfml.core.bytecode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * What the platform changes in the game's classes that neither a class tweaker nor a mixin can: superclasses, classes
 * that are no longer sealed, new constructors and new nested classes. The same table drives the change in the game and the checks before it.
 *
 * @param superclasses the new superclass by class, as internal names; it extends the old one or, like it, only Object
 * @param unsealed     the classes anything may extend
 * @param constructors the descriptors of the constructors classes get; {@link AddedConstructors} puts them there
 * @param nested       the classes the platform nests in a game class, by the outermost one, which must name them for its
 *                     code and theirs to use each other's private members
 */
public record ClassShapes(Map<String, String> superclasses, Set<String> unsealed, Map<String, List<String>> constructors,
		Map<String, List<String>> nested) {
	public ClassShapes {
		superclasses = Map.copyOf(superclasses);
		unsealed = Set.copyOf(unsealed);
		constructors = Map.copyOf(constructors);
		nested = Map.copyOf(nested);
	}

	public static ClassShapes parse(String text) throws JsonException {
		Map<String, Object> json = Json.parseObject(text, Integer.MAX_VALUE);
		Map<String, String> superclasses = new LinkedHashMap<>();
		if (json.get("superclasses") instanceof Map<?, ?> map) map.forEach((name, parent) -> superclasses.put(String.valueOf(name), String.valueOf(parent)));
		Set<String> unsealed = new TreeSet<>();
		if (json.get("unsealed") instanceof List<?> list) list.forEach(name -> unsealed.add(String.valueOf(name)));
		return new ClassShapes(superclasses, unsealed, lists(json.get("constructors")), lists(json.get("nested")));
	}

	private static Map<String, List<String>> lists(Object value) {
		Map<String, List<String>> lists = new LinkedHashMap<>();
		if (value instanceof Map<?, ?> map) {
			map.forEach((name, list) -> lists.put(String.valueOf(name), ((List<?>) list).stream().map(String::valueOf).toList()));
		}
		return lists;
	}

	public String write() {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("superclasses", new TreeMap<>(superclasses));
		json.put("unsealed", unsealed.stream().sorted().toList());
		json.put("constructors", new TreeMap<>(constructors));
		json.put("nested", new TreeMap<>(nested));
		return Json.write(json, true);
	}

	/**
	 * The class that carries the constructors a game class gets, or null where it gets none. Only then may one be looked
	 * for: the runtime library has those, and where it has none, a mod's jar could.
	 */
	public String carrier(String target) {
		return constructors.containsKey(target) ? AddedConstructors.carrier(target) : null;
	}

	/** Changes the class if it is one of these; says whether it did. */
	public boolean apply(ClassNode node) {
		boolean changed = unsealed.contains(node.name) && node.permittedSubclasses != null;
		if (changed) node.permittedSubclasses = null;
		for (String member : nested.getOrDefault(node.name, List.of())) {
			if (node.nestMembers == null) node.nestMembers = new ArrayList<>();
			if (node.nestMembers.contains(member)) continue;
			node.nestMembers.add(member);
			changed = true;
		}
		String parent = superclasses.get(node.name);
		if (parent == null || parent.equals(node.superName)) return changed;
		for (MethodNode method : node.methods) {
			if (!method.name.equals("<init>")) continue;
			MethodInsnNode call = superCall(method, node.superName);
			if (call != null) call.owner = parent;
		}
		node.superName = parent;
		// The generic signature names the old superclass; reflection would contradict the class file.
		node.signature = null;
		return true;
	}

	/** The constructors as {@code ClassIndex} takes them, on top of what mixins add. */
	public Map<String, List<String>> withConstructors(Map<String, List<String>> additions) {
		Map<String, List<String>> all = new HashMap<>(additions);
		constructors.forEach((target, added) -> {
			List<String> members = new ArrayList<>(all.getOrDefault(target, List.of()));
			added.forEach(desc -> members.add("<init>" + desc));
			all.put(target, members);
		});
		return all;
	}

	/** The call of the superclass's constructor, or null in one that calls another of its own class. */
	public static MethodInsnNode superCall(MethodNode constructor, String superName) {
		int created = 0; // objects of the superclass's own type made for an argument
		for (AbstractInsnNode insn : constructor.instructions) {
			if (insn.getOpcode() == Opcodes.NEW && ((TypeInsnNode) insn).desc.equals(superName)) created++;
			if (insn.getOpcode() != Opcodes.INVOKESPECIAL) continue;
			MethodInsnNode call = (MethodInsnNode) insn;
			if (call.name.equals("<init>") && call.owner.equals(superName) && created-- == 0) return call;
		}
		return null;
	}

	/** The classes of a source as they will be. */
	public ClassBytesSource over(ClassBytesSource game) {
		return name -> {
			byte[] data = game.read(name);
			if (data == null || !superclasses.containsKey(name) && !unsealed.contains(name) && !nested.containsKey(name)) return data;
			ClassNode node = game.readNode(name, 0);
			if (node == null || !apply(node)) return data;
			ClassWriter writer = new ClassWriter(0);
			node.accept(writer);
			return writer.toByteArray();
		};
	}
}
