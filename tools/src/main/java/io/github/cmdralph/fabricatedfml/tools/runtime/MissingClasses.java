package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * Finds the classes that hooked and added methods use and one side doesn't have, which the game says with a
 * NoClassDefFoundError when it gets there. A use that the game's own version of the method has on that side is Mojang's.
 *
 * <p>The runtime library's methods that such code calls are looked into as well, and theirs, as far as it is known which
 * method runs: static methods and constructors, with their classes' initializers. A lambda of the library's is not: the
 * platform hands those to what runs them on one side only.
 */
final class MissingClasses {
	/**
	 * @param place   the hooked or added method, as {@code class#name(args)ret}
	 * @param subject the class that isn't there
	 */
	record Use(String place, boolean isHook, String subject, String problem) {
	}

	/** A method of the runtime library, as {@code class#name(args)ret}. */
	private record Library(String at, MethodNode method) {
	}

	private final ClassFiles library;
	private final Predicate<String> present;
	private final Map<String, Map<String, MethodNode>> methods = new HashMap<>();
	private final Map<String, ClassNode> classes = new HashMap<>();

	/** @param present whether the side has a class, by internal name */
	MissingClasses(ClassFiles library, Predicate<String> present) {
		this.library = library;
		this.present = present;
	}

	List<Use> find(HookedCode code) throws IOException {
		List<Use> found = new ArrayList<>();
		for (HookedCode.Unit unit : code.units()) {
			Set<String> games = new HashSet<>();
			for (MethodNode method : unit.games()) games.addAll(uses(method).keySet());
			Map<String, String> problems = new LinkedHashMap<>();
			Deque<Library> waiting = new ArrayDeque<>();
			Set<String> seen = new HashSet<>();
			for (MethodNode method : unit.code()) {
				note(problems, method, games, "");
				follow(method, unit.type(), waiting, seen);
			}
			// Breadth first, so that each class is named with the shortest way to it.
			while (!waiting.isEmpty()) {
				Library next = waiting.poll();
				note(problems, next.method(), games, " in " + next.at());
				follow(next.method(), next.at().substring(0, next.at().indexOf('#')), waiting, seen);
			}
			problems.forEach((type, problem) -> found.add(new Use(unit.place(), unit.isHook(), type, problem)));
		}
		return found;
	}

	private void note(Map<String, String> problems, MethodNode method, Set<String> games, String where) {
		uses(method).forEach((type, verb) -> {
			if (!games.contains(type) && !present.test(type)) problems.putIfAbsent(type, verb + " " + type + where + ", which isn't there");
		});
	}

	/** Adds the library's methods that a method is sure to run. */
	private void follow(MethodNode method, String from, Deque<Library> waiting, Set<String> seen) throws IOException {
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) {
				boolean isExact = call.getOpcode() == Opcodes.INVOKESTATIC || call.getOpcode() == Opcodes.INVOKESPECIAL;
				if (isExact) run(call.owner, call.name + call.desc, call.getOpcode() == Opcodes.INVOKESTATIC, waiting, seen);
			} else if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC && !field.owner.equals(from)) {
				run(field.owner, "<clinit>()V", false, waiting, seen);
			}
		}
	}

	private void run(String owner, String key, boolean isStatic, Deque<Library> waiting, Set<String> seen) throws IOException {
		if (methods(owner) == null) return;
		if (isStatic || key.startsWith("<init>")) add(owner, "<clinit>()V", waiting, seen);
		// A static method may be named through a class below the one that has it.
		for (String type = owner; type != null && methods(type) != null; type = classes.get(type).superName) {
			if (add(type, key, waiting, seen)) return;
		}
	}

	/** @return whether the class has the method */
	private boolean add(String type, String key, Deque<Library> waiting, Set<String> seen) throws IOException {
		MethodNode method = methods(type).get(key);
		if (method == null) return false;
		if (seen.add(type + "#" + key)) waiting.add(new Library(type + "#" + key, method));
		return true;
	}

	/** The methods of a class of the library's, or null where it has no such class. */
	private Map<String, MethodNode> methods(String type) throws IOException {
		Map<String, MethodNode> known = methods.get(type);
		if (known != null) return known;
		byte[] data = library.read(type);
		if (data == null) return null;
		ClassNode node = HookedCode.node(data);
		classes.put(type, node);
		methods.put(type, HookedCode.methods(node));
		return methods.get(type);
	}

	/** By class, what a method does with it first: each use makes the game look for the class. */
	static Map<String, String> uses(MethodNode method) {
		Map<String, String> uses = new LinkedHashMap<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof TypeInsnNode type) {
				String verb = switch (type.getOpcode()) {
					case Opcodes.CHECKCAST -> "casts to";
					case Opcodes.INSTANCEOF -> "tests for";
					default -> "makes";
				};
				use(uses, Type.getObjectType(type.desc), verb);
			} else if (insn instanceof MultiANewArrayInsnNode array) {
				use(uses, Type.getType(array.desc), "makes");
			} else if (insn instanceof MethodInsnNode call) {
				use(uses, Type.getObjectType(call.owner), "calls");
			} else if (insn instanceof FieldInsnNode field) {
				boolean isRead = field.getOpcode() == Opcodes.GETFIELD || field.getOpcode() == Opcodes.GETSTATIC;
				use(uses, Type.getObjectType(field.owner), isRead ? "reads a field of" : "writes a field of");
			} else {
				if (insn instanceof InvokeDynamicInsnNode dynamic) use(uses, Type.getMethodType(dynamic.desc), "names");
				for (Object constant : HookedCode.constants(insn)) {
					if (constant instanceof Type type) use(uses, type, "names");
					else if (constant instanceof Handle handle) use(uses, Type.getObjectType(handle.getOwner()), "calls");
				}
			}
		}
		for (TryCatchBlockNode block : method.tryCatchBlocks) {
			if (block.type != null) use(uses, Type.getObjectType(block.type), "catches");
		}
		return uses;
	}

	private static void use(Map<String, String> uses, Type type, String verb) {
		switch (type.getSort()) {
			case Type.ARRAY -> use(uses, type.getElementType(), verb);
			case Type.OBJECT -> uses.putIfAbsent(type.getInternalName(), verb);
			case Type.METHOD -> {
				for (Type argument : type.getArgumentTypes()) use(uses, argument, "names");
				use(uses, type.getReturnType(), "names");
			}
			default -> {
			}
		}
	}
}
