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

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The {@link Recipe}s for the methods of one of the game's classes, as a file of the runtime library: a class file with the
 * class's name and only the methods that change, which isn't code that could run. With them goes the fingerprint of each of
 * the game's methods they copy from.
 *
 * <p>Lambdas and other synthetic methods have recipes of their own, which go with the methods that use them. The fields the
 * platform adds are in such a file as they are.
 */
public final class ClassRecipes {
	/** Where the files are with what the platform adds to classes, each by the name of its class. */
	public static final String MEMBERS = "fabricated-fml/members/";
	/** Where the files are with the methods it changes. */
	public static final String HOOKS = "fabricated-fml/hooks/";
	public static final String SUFFIX = ".recipe";
	private static final String PRINTS = "Lio/github/cmdralph/fabricatedfml/core/patch/Fingerprints;";
	private static final String FIRST = "Lio/github/cmdralph/fabricatedfml/core/patch/First;";

	private final String name;
	final Map<String, MethodNode> recipes = new LinkedHashMap<>();
	final List<FieldNode> fields;
	private final Map<String, String> prints = new HashMap<>();
	/** The methods with a recipe that no other recipe brings along. */
	private final Set<String> methods = new TreeSet<>();
	/** The added methods that go before the game's of the same name: a mixin that gives only a name takes the first. */
	final Set<String> first = new TreeSet<>();

	private ClassRecipes(ClassNode node) {
		name = node.name;
		fields = node.fields;
		node.methods.forEach(recipe -> recipes.put(key(recipe), recipe));
		if (node.invisibleAnnotations != null) {
			for (AnnotationNode annotation : node.invisibleAnnotations) {
				if (annotation.desc.equals(FIRST)) ((List<?>) annotation.values.get(1)).forEach(method -> first.add((String) method));
				// A file that copies nothing has an empty list, which is read back as none.
				if (!annotation.desc.equals(PRINTS) || annotation.values == null) continue;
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
	 * @param game    the class as it is before any change
	 * @param recipes with frames of the kind {@code F_NEW}
	 * @param fields  those to add
	 */
	public static byte[] write(ClassNode game, List<MethodNode> recipes, List<FieldNode> fields) {
		return write(game, recipes, fields, Set.of());
	}

	/** @param first the added methods that go before the game's of the same name, as {@code name(args)ret} */
	public static byte[] write(ClassNode game, List<MethodNode> recipes, List<FieldNode> fields, Set<String> first) {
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
		if (!first.isEmpty()) {
			AnnotationNode order = new AnnotationNode(FIRST);
			order.values = List.of("value", new ArrayList<>(new TreeSet<>(first)));
			order.accept(writer.visitAnnotation(FIRST, false));
		}
		fields.stream().sorted((a, b) -> (a.name + a.desc).compareTo(b.name + b.desc)).forEach(field -> field.accept(writer));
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

	/** The fingerprint of one of the game's methods that a recipe copies from or replaces. */
	String fingerprint(String method) {
		return prints.get(method);
	}

	/** A method with its synthetic ones that have a recipe, and theirs. */
	Set<String> parts(String method) {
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

	static String key(MethodNode method) {
		return method.name + method.desc;
	}
}
