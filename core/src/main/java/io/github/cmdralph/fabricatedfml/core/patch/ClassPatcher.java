package io.github.cmdralph.fabricatedfml.core.patch;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Makes one of the game's classes the platform's with {@link ClassRecipes}, before any class tweaker or mixin. The first
 * recipe for a method counts, and all of them copy from the class as it was.
 */
public final class ClassPatcher {
	private final ClassNode target;
	private final Map<String, MethodNode> present = new HashMap<>();
	private final Map<String, MethodNode> before = new HashMap<>();
	/** The methods a recipe made, with the recipe and the file it is from. */
	private final Map<String, Made> cooked = new HashMap<>();
	private boolean changed;
	/** The fingerprints of the game's methods, which those who patch one class many times share. */
	private final Map<String, String> prints;
	/** The game's methods to copy from, by name and the fingerprint they were asked for with. */
	private final Map<String, Original> originals = new HashMap<>();
	/** As {@link #origins} found them, until more is applied. */
	private final Map<String, List<String>> origins = new HashMap<>();

	private record Made(MethodNode recipe, ClassRecipes from) {
	}

	public ClassPatcher(ClassNode target) {
		this(target, new HashMap<>());
	}

	ClassPatcher(ClassNode target, Map<String, String> prints) {
		this.target = target;
		this.prints = prints;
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
			if (!names.add(field.name + ":" + field.desc)) continue;
			target.fields.add(field);
			changed = true;
		}
		origins.clear();
		Map<String, String> refused = new TreeMap<>();
		for (String method : recipes.methods()) {
			if (cooked.containsKey(method) || !wanted.test(method)) continue;
			try {
				Map<String, MethodNode> done = new LinkedHashMap<>();
				List<Recipe.Borrowed> borrowed = new ArrayList<>();
				for (String part : recipes.parts(method)) {
					if (cooked.containsKey(part)) continue;
					MethodNode recipe = recipes.recipes.get(part);
					MethodNode result = new MethodNode(recipe.access, recipe.name, recipe.desc, recipe.signature, recipe.exceptions.toArray(String[]::new));
					if (before.containsKey(part)) result.maxStack = before.get(part).maxStack;
					borrowed.addAll(Recipe.cookFound(recipe, result, source -> before.containsKey(source) ? find(source, recipes) : null));
					// A method the game has stays as it is marked; only its code changes.
					if (!before.containsKey(part)) describe(recipe, result);
					done.put(part, result);
				}
				check(borrowed, done.values());
				done.forEach((part, result) -> put(part, result, recipes));
			} catch (IllegalArgumentException e) {
				refused.put(method, e.getMessage());
			}
		}
		return refused;
	}

	/**
	 * What someone else added to a method that others copy from has to be there once: in that method while it is still used,
	 * else in what was copied. A lambda of the game's may go on under another name.
	 */
	private void check(List<Recipe.Borrowed> borrowed, Collection<MethodNode> done) {
		for (Recipe.Borrowed one : borrowed) {
			boolean stays = (before.get(one.source()).access & Opcodes.ACC_SYNTHETIC) == 0 || done.stream().anyMatch(method -> uses(method, one.source()));
			if (stays ? one.along() < 0 : one.left() < 0) continue;
			throw new IllegalArgumentException("What was added after instruction " + (stays ? one.along() : one.left()) + " of " + one.source()
					+ " would be " + (stays ? "there twice" : "lost"));
		}
	}

	private boolean uses(MethodNode method, String key) {
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) {
				if (call.owner.equals(target.name) && key.equals(call.name + call.desc)) return true;
			} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
				for (Object argument : dynamic.bsmArgs) {
					if (argument instanceof Handle handle && handle.getOwner().equals(target.name) && key.equals(handle.getName() + handle.getDesc())) return true;
				}
			}
		}
		return false;
	}

	/** Whether anything is no longer as it was. */
	boolean changed() {
		return changed;
	}

	/**
	 * Where each instruction of a method is from, in order: {@code name(args)ret#i} for the i-th of one of the game's methods
	 * as it was, null for one a recipe brings; null where there is no such method.
	 */
	List<String> origins(String method) {
		return origins.computeIfAbsent(method, this::traceOrigins);
	}

	private List<String> traceOrigins(String method) {
		List<String> origins = new ArrayList<>();
		Made made = cooked.get(method);
		if (made == null) {
			MethodNode own = before.get(method);
			if (own == null) return null;
			for (int i = 0, size = Recipe.code(own).size(); i < size; i++) origins.add(method + "#" + i);
			return origins;
		}
		for (AbstractInsnNode insn : made.recipe().instructions) {
			if (insn instanceof InvokeDynamicInsnNode dynamic && Recipe.isCopy(dynamic)) {
				String source = (String) dynamic.bsmArgs[0];
				int[] starts = find(source, made.from()).starts();
				for (int i = starts[(Integer) dynamic.bsmArgs[1]]; i < starts[(Integer) dynamic.bsmArgs[2]]; i++) origins.add(source + "#" + i);
			} else if (insn.getOpcode() >= 0) {
				origins.add(null);
			}
		}
		return origins;
	}

	/** The class that is being patched. */
	ClassNode node() {
		return target;
	}

	/** A method as it is now, or null. */
	MethodNode method(String key) {
		return present.get(key);
	}

	private void put(String key, MethodNode result, ClassRecipes from) {
		cooked.put(key, new Made(from.recipes.get(key), from));
		changed = true;
		MethodNode there = present.get(key);
		if (there != null) {
			take(result, there);
			if (result.instructions.size() > 0 && (there.access & Opcodes.ACC_ABSTRACT) != 0) {
				there.access &= ~Opcodes.ACC_ABSTRACT;
				// An enum is abstract only for the methods that each of its constants has a body of its own for.
				if ((target.access & Opcodes.ACC_ENUM) != 0 && target.methods.stream().noneMatch(ClassPatcher::isAbstract)) {
					target.access &= ~Opcodes.ACC_ABSTRACT;
				}
			}
		} else {
			present.put(key, result);
			target.methods.add(result);
		}
	}

	private static boolean isAbstract(MethodNode method) {
		return (method.access & Opcodes.ACC_ABSTRACT) != 0;
	}

	private Original find(String key, ClassRecipes recipes) {
		String fingerprint = recipes.fingerprint(key);
		Original found = fingerprint == null ? null : originals.computeIfAbsent(key + " " + fingerprint, asked -> {
			MethodNode method = before.get(key);
			return Original.find(method, prints.computeIfAbsent(key, one -> Original.fingerprint(method)), fingerprint);
		});
		if (found == null) throw new IllegalArgumentException("Something else has changed " + key + " of " + target.name);
		return found;
	}

	/** What a method is marked with and how its parameters are called. */
	private static void describe(MethodNode from, MethodNode to) {
		to.visibleAnnotations = from.visibleAnnotations;
		to.invisibleAnnotations = from.invisibleAnnotations;
		to.visibleTypeAnnotations = from.visibleTypeAnnotations;
		to.invisibleTypeAnnotations = from.invisibleTypeAnnotations;
		to.visibleAnnotableParameterCount = from.visibleAnnotableParameterCount;
		to.visibleParameterAnnotations = from.visibleParameterAnnotations;
		to.invisibleAnnotableParameterCount = from.invisibleAnnotableParameterCount;
		to.invisibleParameterAnnotations = from.invisibleParameterAnnotations;
		to.parameters = from.parameters;
		to.annotationDefault = from.annotationDefault;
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
