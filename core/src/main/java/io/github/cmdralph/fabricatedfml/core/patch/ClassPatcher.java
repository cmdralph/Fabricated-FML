package io.github.cmdralph.fabricatedfml.core.patch;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Makes one of the game's classes the platform's with {@link ClassRecipes}, before any class tweaker or mixin. The first
 * recipe for a method counts, and all of them copy from the class as it was.
 */
public final class ClassPatcher {
	private final ClassNode target;
	private final Map<String, MethodNode> present = new HashMap<>();
	private final Map<String, MethodNode> before = new HashMap<>();
	private final Set<String> cooked = new HashSet<>();

	public ClassPatcher(ClassNode target) {
		this.target = target;
		for (MethodNode method : target.methods) {
			present.put(ClassRecipes.key(method), method);
			before.put(ClassRecipes.key(method), copy(method));
		}
	}

	/**
	 * Makes methods the platform's, each with the synthetic ones it brings along, or leaves it as it is, and adds all the
	 * fields.
	 *
	 * @param wanted which of {@link ClassRecipes#methods}
	 * @return those of the wanted ones that stayed as they were, with why: the game's code isn't what it was at build time
	 */
	public Map<String, String> apply(ClassRecipes recipes, Predicate<String> wanted) {
		if (!target.name.equals(recipes.name())) throw new IllegalArgumentException("The recipes of " + recipes.name() + " aren't for " + target.name);
		Set<String> names = new HashSet<>();
		target.fields.forEach(field -> names.add(field.name + ":" + field.desc));
		for (FieldNode field : recipes.fields) {
			if (names.add(field.name + ":" + field.desc)) target.fields.add(field);
		}
		Map<String, Original> originals = new HashMap<>();
		Map<String, String> refused = new TreeMap<>();
		for (String method : recipes.methods()) {
			if (cooked.contains(method) || !wanted.test(method)) continue;
			try {
				Map<String, MethodNode> done = new LinkedHashMap<>();
				for (String part : recipes.parts(method)) {
					if (cooked.contains(part)) continue;
					MethodNode recipe = recipes.recipes.get(part);
					MethodNode result = new MethodNode(recipe.access, recipe.name, recipe.desc, recipe.signature, recipe.exceptions.toArray(String[]::new));
					if (before.containsKey(part)) result.maxStack = before.get(part).maxStack;
					Recipe.cookFound(recipe, result, source -> before.containsKey(source)
							? originals.computeIfAbsent(source, key -> find(key, recipes.fingerprint(key))) : null);
					done.put(part, result);
				}
				done.forEach(this::put);
			} catch (IllegalArgumentException e) {
				refused.put(method, e.getMessage());
			}
		}
		return refused;
	}

	private void put(String key, MethodNode result) {
		cooked.add(key);
		MethodNode there = present.get(key);
		if (there != null) {
			take(result, there);
		} else {
			present.put(key, result);
			target.methods.add(result);
		}
	}

	private Original find(String key, String fingerprint) {
		Original found = fingerprint == null ? null : Original.find(before.get(key), fingerprint);
		if (found == null) throw new IllegalArgumentException("Something else has changed " + key + " of " + target.name);
		return found;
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
}
