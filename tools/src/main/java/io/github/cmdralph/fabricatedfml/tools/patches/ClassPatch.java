package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.AnalyzerException;

import io.github.cmdralph.fabricatedfml.tools.CanonicalCode;

/** The recipes that make one of the game's classes the platform's. */
final class ClassPatch {
	private static final double ALIKE = 0.3;

	final ClassNode game;
	final ClassNode platform;
	/** The recipes by the name and descriptor their method has in the game's class. */
	final Map<String, RecipeWriter.Written> recipes = new LinkedHashMap<>();
	final Map<String, String> failures = new LinkedHashMap<>();
	/** What the platform's lambdas are called in the patched class, by name and descriptor. */
	private final Map<String, String> names = new HashMap<>();
	private final Map<String, MethodNode> before = new LinkedHashMap<>();
	private final Map<String, MethodNode> after = new LinkedHashMap<>();
	private final Set<String> taken = new HashSet<>();
	private final Deque<Runnable> waiting = new ArrayDeque<>();

	ClassPatch(ClassNode game, ClassNode platform) {
		this.game = game;
		this.platform = platform;
		game.methods.forEach(method -> before.put(method.name + method.desc, method));
		platform.methods.forEach(method -> after.put(method.name + method.desc, method));
		game.methods.forEach(method -> taken.add(method.name));
	}

	void run() {
		for (MethodNode method : platform.methods) {
			boolean lambda = method.name.startsWith("lambda$") && (method.access & Opcodes.ACC_SYNTHETIC) != 0;
			if (lambda || (method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
			MethodNode original = before.get(method.name + method.desc);
			if (original != null && (original.access & Opcodes.ACC_ABSTRACT) == 0) {
				if (!CanonicalCode.of(game, original).equals(CanonicalCode.of(platform, method))) write(method.name, original, method);
			} else if ((method.access & Opcodes.ACC_BRIDGE) == 0) {
				write(method.name, null, method);
			}
			while (!waiting.isEmpty()) waiting.poll().run();
		}
	}

	private static String read(Handle handle, ClassNode owner) {
		return CanonicalCode.lambda(owner, handle) == null ? handle.toString() : "lambda" + handle.getDesc();
	}

	private Alignment align(MethodNode original, MethodNode method) {
		return Alignment.of(original, handle -> read(handle, game), method, handle -> read(handle, platform));
	}

	private void write(String name, MethodNode original, MethodNode method) {
		Alignment alignment = original == null ? null : align(original, method);
		if (original == null) {
			for (MethodNode candidate : game.methods) {
				if (candidate.instructions.size() == 0) continue;
				Alignment other = align(candidate, method);
				if (other.share() > ALIKE && (alignment == null || other.matched > alignment.matched)) {
					original = candidate;
					alignment = other;
				}
			}
		}
		if (original == null) {
			original = new MethodNode(method.access, "none", method.desc, null, null);
			original.maxLocals = Type.getArgumentsAndReturnSizes(method.desc) >> 2;
			alignment = align(original, method);
		}
		pair(original, method, alignment);
		try {
			MethodNode as = new MethodNode(method.access, name, method.desc, method.signature, method.exceptions.toArray(String[]::new));
			RecipeWriter.Written written = new RecipeWriter(game.name, original, method, alignment, this::renamed).write();
			as.instructions = written.recipe().instructions;
			as.tryCatchBlocks = written.recipe().tryCatchBlocks;
			as.localVariables = written.recipe().localVariables;
			as.maxLocals = written.recipe().maxLocals;
			as.maxStack = written.recipe().maxStack;
			recipes.put(name + method.desc, new RecipeWriter.Written(as, written.copied(), written.size()));
		} catch (AnalyzerException | RuntimeException e) {
			failures.put(name + method.desc, e.toString());
		}
	}

	/** Names the lambdas a method makes: as the game does where it makes the same one there. */
	private void pair(MethodNode original, MethodNode method, Alignment alignment) {
		List<AbstractInsnNode> now = io.github.cmdralph.fabricatedfml.core.patch.Recipe.code(method);
		List<AbstractInsnNode> then = io.github.cmdralph.fabricatedfml.core.patch.Recipe.code(original);
		boolean itself = before.get(method.name + method.desc) == original || names.containsKey(method.name + method.desc);
		for (int i = 0; i < now.size(); i++) {
			if (!(now.get(i) instanceof InvokeDynamicInsnNode dynamic)) continue;
			for (int a = 0; a < dynamic.bsmArgs.length; a++) {
				if (!(dynamic.bsmArgs[a] instanceof Handle handle)) continue;
				MethodNode body = CanonicalCode.lambda(platform, handle);
				if (body == null || names.containsKey(body.name + body.desc)) continue;
				MethodNode counterpart = alignment.original[i] < 0 ? null
						: CanonicalCode.lambda(game, (Handle) ((InvokeDynamicInsnNode) then.get(alignment.original[i])).bsmArgs[a]);
				if (counterpart != null && (itself || CanonicalCode.of(game, counterpart).equals(CanonicalCode.of(platform, body)))) {
					names.put(body.name + body.desc, counterpart.name);
					if (!CanonicalCode.of(game, counterpart).equals(CanonicalCode.of(platform, body))) waiting.add(() -> write(counterpart.name, counterpart, body));
				} else {
					String name = body.name;
					while (!taken.add(name)) name += "$";
					names.put(body.name + body.desc, name);
					String own = name;
					waiting.add(() -> write(own, null, body));
				}
			}
		}
	}

	private Handle renamed(Handle handle) {
		String name = handle.getOwner().equals(platform.name) ? names.get(handle.getName() + handle.getDesc()) : null;
		return name == null ? handle : new Handle(handle.getTag(), handle.getOwner(), name, handle.getDesc(), handle.isInterface());
	}

	List<String> lambdas() {
		return new ArrayList<>(names.values());
	}
}
