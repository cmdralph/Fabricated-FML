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
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * What the platform changes in the game's classes that neither a class tweaker nor a mixin can: superclasses, classes
 * that are no longer sealed or abstract, new constructors and new nested classes. The same table drives the change in the game
 * and the checks before it.
 *
 * @param superclasses the new superclass by class, as internal names; it extends the old one or, like it, only Object
 * @param unsealed     the classes anything may extend
 * @param concrete     the classes that can be created, which they can once every method of theirs has a body
 * @param superCalls   by class and constructor, as {@code <init>(args)V}, what a constructor of the game's calls of the new
 *                     superclass where the hook that does it isn't there: the descriptor of that one's constructor, then each
 *                     argument: a parameter's slot, a class's descriptor, an {@code int} after {@code =} or {@code null}
 * @param constructors the descriptors of the constructors classes get; {@link AddedConstructors} puts them there
 * @param nested       the classes the platform nests in a game class, by the outermost one, which must name them for its
 *                     code and theirs to use each other's private members
 */
public record ClassShapes(Map<String, String> superclasses, Set<String> unsealed, Set<String> concrete,
		Map<String, Map<String, List<String>>> superCalls, Map<String, List<String>> constructors, Map<String, List<String>> nested) {
	public ClassShapes {
		superclasses = Map.copyOf(superclasses);
		unsealed = Set.copyOf(unsealed);
		concrete = Set.copyOf(concrete);
		superCalls = Map.copyOf(superCalls);
		constructors = Map.copyOf(constructors);
		nested = Map.copyOf(nested);
	}

	/** Where no class is made concrete and every constructor can call its new superclass's as it is. */
	public ClassShapes(Map<String, String> superclasses, Set<String> unsealed, Map<String, List<String>> constructors,
			Map<String, List<String>> nested) {
		this(superclasses, unsealed, Set.of(), Map.of(), constructors, nested);
	}

	public static ClassShapes parse(String text) throws JsonException {
		Map<String, Object> json = Json.parseObject(text, Integer.MAX_VALUE);
		Map<String, String> superclasses = new LinkedHashMap<>();
		if (json.get("superclasses") instanceof Map<?, ?> map) map.forEach((name, parent) -> superclasses.put(String.valueOf(name), String.valueOf(parent)));
		Map<String, Map<String, List<String>>> superCalls = new LinkedHashMap<>();
		if (json.get("superCalls") instanceof Map<?, ?> map) map.forEach((name, calls) -> superCalls.put(String.valueOf(name), lists(calls)));
		return new ClassShapes(superclasses, names(json.get("unsealed")), names(json.get("concrete")), superCalls, lists(json.get("constructors")),
				lists(json.get("nested")));
	}

	private static Set<String> names(Object value) {
		Set<String> names = new TreeSet<>();
		if (value instanceof List<?> list) list.forEach(name -> names.add(String.valueOf(name)));
		return names;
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
		json.put("concrete", concrete.stream().sorted().toList());
		Map<String, Object> calls = new TreeMap<>();
		superCalls.forEach((name, some) -> calls.put(name, new TreeMap<>(some)));
		json.put("superCalls", calls);
		json.put("constructors", new TreeMap<>(constructors));
		json.put("nested", new TreeMap<>(nested));
		return Json.write(json, true);
	}

	/** Changes the class if it is one of these; says whether it did. */
	public boolean apply(ClassNode node) {
		boolean changed = unsealed.contains(node.name) && node.permittedSubclasses != null;
		if (changed) node.permittedSubclasses = null;
		if (concrete.contains(node.name) && (node.access & Opcodes.ACC_ABSTRACT) != 0
				&& node.methods.stream().noneMatch(method -> (method.access & Opcodes.ACC_ABSTRACT) != 0)) {
			node.access &= ~Opcodes.ACC_ABSTRACT;
			// Reflection reads a nested class's flags from here.
			node.innerClasses.stream().filter(inner -> inner.name.equals(node.name)).forEach(inner -> inner.access &= ~Opcodes.ACC_ABSTRACT);
			changed = true;
		}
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
			if (call == null) continue;
			call.owner = parent;
			List<String> other = superCalls.getOrDefault(node.name, Map.of()).get(method.name + method.desc);
			if (other != null) handOver(method, call, other);
		}
		node.superName = parent;
		// The generic signature names the old superclass; reflection would contradict the class file.
		node.signature = null;
		return true;
	}

	/** Drops what the game's code would hand the old superclass's constructor, and gives the new one's what it takes. */
	private static void handOver(MethodNode constructor, MethodInsnNode call, List<String> other) {
		Type[] had = Type.getArgumentTypes(call.desc);
		Type[] takes = Type.getArgumentTypes(other.get(0));
		InsnList code = new InsnList();
		for (int i = had.length - 1; i >= 0; i--) code.add(new InsnNode(had[i].getSize() == 2 ? Opcodes.POP2 : Opcodes.POP));
		for (int i = 0; i < takes.length; i++) {
			String from = other.get(i + 1);
			if (from.equals("null")) code.add(new InsnNode(Opcodes.ACONST_NULL));
			else if (from.startsWith("L") || from.startsWith("[")) code.add(new LdcInsnNode(Type.getType(from)));
			else if (from.startsWith("=")) code.add(new LdcInsnNode(Integer.valueOf(from.substring(1))));
			else code.add(new VarInsnNode(takes[i].getOpcode(Opcodes.ILOAD), Integer.parseInt(from)));
		}
		constructor.instructions.insertBefore(call, code);
		call.desc = other.get(0);
		// This counts the object itself too.
		constructor.maxStack = Math.max(constructor.maxStack, Type.getArgumentsAndReturnSizes(call.desc) >> 2);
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
			if (data == null || !superclasses.containsKey(name) && !unsealed.contains(name) && !concrete.contains(name) && !nested.containsKey(name)) {
				return data;
			}
			ClassNode node = game.readNode(name, 0);
			if (node == null || !apply(node)) return data;
			ClassWriter writer = new ClassWriter(0);
			node.accept(writer);
			return writer.toByteArray();
		};
	}
}
