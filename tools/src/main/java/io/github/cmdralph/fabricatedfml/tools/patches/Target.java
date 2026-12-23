package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;

import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;

/**
 * One of the game's classes with what was picked and written for it.
 *
 * @param vanilla the game's class file
 * @param patched the patched class, under the names its recipes use
 */
record Target(String name, byte[] vanilla, ClassNode patched, Helpers helpers, List<Selection.Picked> picked, ClassPatch patch) {
	Map<String, ClassPatch.Draft> drafts() {
		return patch.drafts();
	}

	/** The game's class, read anew: cooking changes what it is given. */
	ClassNode game() {
		return Games.node(vanilla, 0);
	}

	/**
	 * A method with the lambdas that have recipes of their own, and theirs, and after them the keys of the lambdas among
	 * them that couldn't be written.
	 */
	Parts parts(String method) {
		Set<String> parts = new LinkedHashSet<>();
		Set<String> failed = new TreeSet<>();
		Deque<String> waiting = new ArrayDeque<>(List.of(method));
		while (!waiting.isEmpty()) {
			String part = waiting.poll();
			if (!parts.add(part)) continue;
			for (AbstractInsnNode insn : drafts().get(part).recipe().instructions) {
				if (!(insn instanceof InvokeDynamicInsnNode dynamic)) continue;
				for (Object argument : dynamic.bsmArgs) {
					if (!(argument instanceof Handle handle) || !handle.getOwner().equals(name)) continue;
					String key = handle.getName() + handle.getDesc();
					ClassPatch.Draft draft = drafts().get(key);
					if (draft != null && draft.kind() == null) waiting.add(key);
					else if (draft == null && patch.failedLambdas().contains(key)) failed.add(key);
				}
			}
		}
		return new Parts(new ArrayList<>(parts), failed);
	}

	record Parts(List<String> keys, Set<String> failed) {
	}

	/** The methods with a recipe of their own, sorted. */
	Set<String> methods() {
		Set<String> methods = new TreeSet<>();
		drafts().forEach((key, draft) -> {
			if (draft.kind() != null) methods.add(key);
		});
		return methods;
	}

	/** Drops the lambdas no method with a recipe leads to. */
	void prune() {
		Set<String> reached = new TreeSet<>();
		methods().forEach(method -> reached.addAll(parts(method).keys()));
		drafts().keySet().retainAll(reached);
	}

	/**
	 * The variables of an enclosing method, and the enclosing object, that the platform's nested class keeps and the game's
	 * doesn't: fields the compiler made, which the class gets with the methods that use them.
	 */
	List<FieldNode> captured() {
		Set<String> used = new TreeSet<>();
		// Of the platform's methods, as what a recipe copies isn't in it.
		patched.methods.stream().filter(method -> drafts().containsKey(method.name + method.desc)).forEach(method -> {
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof FieldInsnNode field && field.owner.equals(name)) used.add(field.name + ":" + field.desc);
			}
		});
		game().fields.forEach(field -> used.remove(field.name + ":" + field.desc));
		return patched.fields.stream()
				.filter(field -> (field.access & Opcodes.ACC_SYNTHETIC) != 0 && used.contains(field.name + ":" + field.desc)).toList();
	}

	/** The class's recipe file. */
	byte[] file() {
		byte[] file = ClassRecipes.write(game(), drafts().values().stream().map(ClassPatch.Draft::recipe).toList(), captured());
		ClassNode node = Games.node(file, 0);
		// Recipes that copy nothing and replace nothing leave the list of fingerprints empty, which the reader doesn't take.
		if (node.invisibleAnnotations == null || !node.invisibleAnnotations.removeIf(annotation -> annotation.values == null)) return file;
		ClassWriter writer = new ClassWriter(0);
		node.accept(writer);
		return writer.toByteArray();
	}
}
