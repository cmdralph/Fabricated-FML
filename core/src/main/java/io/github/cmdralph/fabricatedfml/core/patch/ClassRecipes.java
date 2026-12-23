package io.github.cmdralph.fabricatedfml.core.patch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The {@link Recipe}s for the methods of one of the game's classes, as a file of the runtime library: a class file with the
 * class's name and only the methods that change, which isn't code that could run. With them goes the fingerprint of each of
 * the game's methods they copy from.
 *
 * <p>Lambdas and other synthetic methods have recipes of their own, which go with the methods that use them.
 */
public final class ClassRecipes {
	/** Where the files are, each by the name of its class. */
	public static final String FOLDER = "fabricated-fml/hooks/";
	public static final String SUFFIX = ".recipe";
	private static final String PRINTS = "Lio/github/cmdralph/fabricatedfml/core/patch/Fingerprints;";

	private final String name;
	private final Map<String, MethodNode> recipes = new LinkedHashMap<>();
	private final Map<String, String> prints = new HashMap<>();
	/** The methods with a recipe that no other recipe brings along. */
	private final Set<String> methods = new TreeSet<>();

	private ClassRecipes(ClassNode node) {
		name = node.name;
		node.methods.forEach(recipe -> recipes.put(key(recipe), recipe));
		if (node.invisibleAnnotations != null) {
			for (AnnotationNode annotation : node.invisibleAnnotations) {
				if (!annotation.desc.equals(PRINTS)) continue;
				for (int i = 0; i < annotation.values.size(); i += 2) prints.put((String) annotation.values.get(i), (String) annotation.values.get(i + 1));
			}
		}
		recipes.forEach((key, recipe) -> {
			if (!isPart(recipe)) methods.add(key);
		});
	}

	/**
	 * The file for a class.
	 *
	 * @param recipes with frames of the kind {@code F_NEW}
	 * @param game    the class as it is before any change
	 */
	public static byte[] write(ClassNode game, List<MethodNode> recipes) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, game.name, null, "java/lang/Object", null);
		Map<String, String> prints = new TreeMap<>();
		Map<String, MethodNode> methods = new HashMap<>();
		game.methods.forEach(method -> methods.put(key(method), method));
		for (MethodNode recipe : recipes) {
			if (methods.containsKey(key(recipe))) prints.put(key(recipe), Original.fingerprint(methods.get(key(recipe))));
			for (AbstractInsnNode insn : recipe.instructions) {
				if (!(insn instanceof InvokeDynamicInsnNode dynamic) || !Recipe.isCopy(dynamic)) continue;
				String source = (String) dynamic.bsmArgs[0];
				if (!methods.containsKey(source)) throw new IllegalArgumentException(game.name + " has no method " + source);
				prints.computeIfAbsent(source, key -> Original.fingerprint(methods.get(key)));
			}
		}
		AnnotationNode annotation = new AnnotationNode(PRINTS);
		annotation.values = new ArrayList<>();
		prints.forEach((source, print) -> annotation.values.addAll(List.of(source, print)));
		annotation.accept(writer.visitAnnotation(PRINTS, false));
		recipes.stream().sorted((a, b) -> key(a).compareTo(key(b))).forEach(recipe -> recipe.accept(writer));
		writer.visitEnd();
		return writer.toByteArray();
	}

	public static ClassRecipes read(byte[] file) {
		ClassNode node = new ClassNode();
		new ClassReader(file).accept(node, ClassReader.EXPAND_FRAMES);
		return new ClassRecipes(node);
	}

	/** The class, by internal name. */
	public String name() {
		return name;
	}

	/** The methods that change, as {@code name(args)ret}, without the synthetic ones that go with them. */
	public Set<String> methods() {
		return methods;
	}

	/**
	 * Makes methods the platform's, each with the synthetic ones it brings along, or leaves it as it is.
	 *
	 * @param target the game's class, before any mixin
	 * @param wanted which of {@link #methods}
	 * @return those of the wanted ones that stayed as they were, with why: the game's code isn't what it was at build time
	 */
	public Map<String, String> apply(ClassNode target, Predicate<String> wanted) {
		if (!target.name.equals(name)) throw new IllegalArgumentException("The recipes of " + name + " aren't for " + target.name);
		Map<String, MethodNode> present = new HashMap<>();
		Map<String, MethodNode> before = new HashMap<>();
		for (MethodNode method : target.methods) {
			present.put(key(method), method);
			before.put(key(method), copy(method));
		}
		Map<String, Original> originals = new HashMap<>();
		Map<String, MethodNode> cooked = new LinkedHashMap<>();
		Map<String, String> refused = new TreeMap<>();
		for (String method : methods) {
			if (!wanted.test(method)) continue;
			try {
				Map<String, MethodNode> done = new LinkedHashMap<>();
				for (String part : parts(method)) {
					if (cooked.containsKey(part)) continue;
					MethodNode recipe = recipes.get(part);
					MethodNode result = new MethodNode(recipe.access, recipe.name, recipe.desc, recipe.signature, recipe.exceptions.toArray(String[]::new));
					if (before.containsKey(part)) result.maxStack = before.get(part).maxStack;
					Recipe.cookFound(recipe, result, source -> before.containsKey(source) ? originals.computeIfAbsent(source, key -> find(key, before.get(key))) : null);
					done.put(part, result);
				}
				cooked.putAll(done);
			} catch (IllegalArgumentException e) {
				refused.put(method, e.getMessage());
			}
		}
		cooked.forEach((key, result) -> {
			MethodNode there = present.get(key);
			if (there == null) target.methods.add(result);
			else take(result, there);
		});
		return refused;
	}

	private Original find(String key, MethodNode method) {
		Original found = prints.containsKey(key) ? Original.find(method, prints.get(key)) : null;
		if (found == null) throw new IllegalArgumentException("Something else has changed " + key + " of " + name);
		return found;
	}

	/** A method with its synthetic ones that have a recipe, and theirs. */
	private Set<String> parts(String method) {
		Set<String> parts = new LinkedHashSet<>();
		Deque<String> waiting = new ArrayDeque<>(List.of(method));
		while (!waiting.isEmpty()) {
			String part = waiting.poll();
			if (!parts.add(part)) continue;
			for (AbstractInsnNode insn : recipes.get(part).instructions) {
				if (insn instanceof MethodInsnNode call) part(call.owner, call.name + call.desc, waiting);
				else if (insn instanceof InvokeDynamicInsnNode dynamic) {
					for (Object argument : dynamic.bsmArgs) {
						if (argument instanceof Handle handle) part(handle.getOwner(), handle.getName() + handle.getDesc(), waiting);
					}
				}
			}
		}
		return parts;
	}

	private void part(String owner, String key, Deque<String> waiting) {
		MethodNode recipe = owner.equals(name) ? recipes.get(key) : null;
		if (recipe != null && isPart(recipe)) waiting.add(key);
	}

	private static boolean isPart(MethodNode method) {
		return (method.access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) == Opcodes.ACC_SYNTHETIC;
	}

	private static MethodNode copy(MethodNode method) {
		MethodNode copy = new MethodNode(method.access, method.name, method.desc, null, null);
		take(method, copy);
		return copy;
	}

	/** Gives a method another's code; both are the same method, so their labels may be shared. */
	private static void take(MethodNode from, MethodNode to) {
		to.instructions = from.instructions;
		to.tryCatchBlocks = from.tryCatchBlocks;
		to.localVariables = from.localVariables;
		to.visibleLocalVariableAnnotations = from.visibleLocalVariableAnnotations;
		to.invisibleLocalVariableAnnotations = from.invisibleLocalVariableAnnotations;
		to.maxStack = from.maxStack;
		to.maxLocals = from.maxLocals;
	}

	private static String key(MethodNode method) {
		return method.name + method.desc;
	}
}
