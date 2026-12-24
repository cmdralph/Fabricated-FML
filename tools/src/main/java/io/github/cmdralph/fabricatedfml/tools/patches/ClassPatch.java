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
import java.util.function.Predicate;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.AnalyzerException;

import io.github.cmdralph.fabricatedfml.core.patch.Recipe;
import io.github.cmdralph.fabricatedfml.tools.CanonicalCode;
import io.github.cmdralph.fabricatedfml.tools.CopiedCode;
import io.github.cmdralph.fabricatedfml.tools.PlatformKind;
import io.github.cmdralph.fabricatedfml.tools.References;

/** The recipes that make one of the game's classes the platform's. */
final class ClassPatch {
	/** The share of its instructions a method the game lacks has from one of the game's to take that one as its source. */
	private static final double ALIKE = 0.3;
	/** The shortest runs copied from other methods: long ones at first, any when too much of the game's code would be written. */
	private static final int[] RUNS = {4, 1};

	/** @param kind what the method is to the game, or null for a lambda, which goes with the method that makes it */
	record Draft(MethodNode recipe, Selection.Kind kind) {
	}

	private final ClassNode game;
	private final ClassNode platform;
	private final CopiedCode copied;
	private final HookRules rules;
	private final PlatformKind kind;
	/** The platform's methods, by name and descriptor. */
	private final Set<String> platforms = new HashSet<>();
	/** The recipes by the name and descriptor their method has in the game's class. */
	private final Map<String, Draft> drafts = new LinkedHashMap<>();
	private final Map<String, LeftOut> failures = new LinkedHashMap<>();
	private final Set<String> failedLambdas = new HashSet<>();
	/** What the platform's lambdas are called in the game's class, by their name and descriptor in the patched one. */
	private final Map<String, String> names = new HashMap<>();
	/** The game's lambdas a platform's lambda stands for. */
	private final Set<String> claimed = new HashSet<>();
	private final Map<String, MethodNode> originals = new LinkedHashMap<>();
	private final Set<String> taken = new HashSet<>();
	private final Deque<Runnable> waiting = new ArrayDeque<>();

	ClassPatch(ClassNode game, ClassNode platform, CopiedCode copied, HookRules rules, PlatformKind kind) {
		this.kind = kind;
		this.game = game;
		this.platform = platform;
		this.copied = copied;
		this.rules = rules;
		game.methods.forEach(method -> originals.put(method.name + method.desc, method));
		game.methods.forEach(method -> taken.add(method.name));
		platform.methods.forEach(method -> platforms.add(method.name + method.desc));
	}

	Map<String, Draft> drafts() {
		return drafts;
	}

	/** The recipes that couldn't be written, by the key they would have had. */
	Map<String, LeftOut> failures() {
		return failures;
	}

	/** The lambdas among the failures: what makes one of them can't stay, as it would make the game's. */
	Set<String> failedLambdas() {
		return failedLambdas;
	}

	/** Writes a recipe for each picked method and for the lambdas that need one. */
	void write(List<Selection.Picked> picked) {
		// Methods the game has go first, so that those it lacks know which of the game's lambdas change.
		for (boolean changed : new boolean[] {true, false}) {
			for (Selection.Picked one : picked) {
				if (changed != (one.kind() == Selection.Kind.CHANGED)) continue;
				write(one.method().name, one.original(), one.method(), one.kind());
				while (!waiting.isEmpty()) waiting.poll().run();
			}
		}
	}

	private static String read(Handle handle, ClassNode owner) {
		return CanonicalCode.lambda(owner, handle) == null ? handle.toString() : "lambda" + handle.getDesc();
	}

	private Alignment align(MethodNode original, MethodNode method) {
		return Alignment.of(original, handle -> read(handle, game), method, handle -> read(handle, platform), kind.namedVariables());
	}

	/** The game's method most of a method it lacks is from, or null. */
	private MethodNode likeliest(MethodNode method) {
		MethodNode likeliest = null;
		int matched = 0;
		for (MethodNode candidate : game.methods) {
			if (candidate.instructions.size() == 0) continue;
			Alignment other = align(candidate, method);
			if (other.share() > ALIKE && other.matched > matched) {
				likeliest = candidate;
				matched = other.matched;
			}
		}
		return likeliest;
	}

	/**
	 * @param original the game's method the code is from, when it is known
	 * @param kind     null for a lambda
	 */
	private void write(String name, MethodNode original, MethodNode method, Selection.Kind kind) {
		String key = name + method.desc;
		if (kind == null) failedLambdas.add(key);
		MethodNode own = originals.get(key);
		if (original == null) original = likeliest(method);
		Alignment alignment = original == null ? null : align(original, method);
		pair(method, original, alignment, own != null && own == original);
		List<MethodNode> sources = new ArrayList<>();
		if (original != null) sources.add(original);
		for (MethodNode other : game.methods) {
			if (other != original && other.instructions.size() > 0) sources.add(other);
		}
		try {
			RecipeWriter.Written written = written(name, own, sources, alignment, method);
			String run = copied(method, written);
			if (run != null) {
				failures.put(key, new LeftOut(game.name + "#" + key, LeftOut.Reason.VANILLA_CODE, run));
				return;
			}
			MethodNode recipe = written.recipe();
			// Nothing compiled against the platform overrides an added method, and a subclass of the game's with it must still load.
			if (own == null && kind != null) recipe.access &= ~Opcodes.ACC_FINAL;
			drafts.put(key, new Draft(recipe, kind));
			failedLambdas.remove(key);
		} catch (AnalyzerException | RuntimeException e) {
			failures.put(key, new LeftOut(game.name + "#" + key, LeftOut.Reason.CANNOT_BE_WRITTEN, e.getMessage()));
		}
	}

	/** The first recipe without a long run of the game's code, or else the last one tried. */
	private RecipeWriter.Written written(String name, MethodNode own, List<MethodNode> sources, Alignment alignment, MethodNode method)
			throws AnalyzerException {
		MethodNode as = new MethodNode(method.access, name, method.desc, method.signature, method.exceptions.toArray(String[]::new));
		as.instructions = method.instructions;
		as.tryCatchBlocks = method.tryCatchBlocks;
		as.localVariables = method.localVariables;
		as.maxLocals = method.maxLocals;
		as.maxStack = method.maxStack;
		// A call site that names a lambda of the class is written, so that the lambda's recipe is found from it.
		Predicate<AbstractInsnNode> never = insn -> insn instanceof InvokeDynamicInsnNode dynamic && namesLambda(dynamic);
		Function<Handle, String> before = handle -> read(handle, game);
		Function<Handle, String> after = handle -> read(handle, platform);
		RecipeWriter.Written written = null;
		for (int atLeast : RUNS) {
			for (boolean inOrder : new boolean[] {false, true}) {
				Matching matching = Matching.of(sources, alignment, as, before, after, never, atLeast, inOrder);
				written = new RecipeWriter(game.name, own, sources, as, matching, this::renamed, rules::redirect).write();
				if (!written.torn()) break;
			}
			if (copied(method, written) == null) return written;
		}
		return written;
	}

	/** The run of a vanilla method's code that the recipe writes, or null. */
	private String copied(MethodNode method, RecipeWriter.Written written) {
		return copied.find(CanonicalCode.written(platform, method, insn -> !written.written().contains(insn)));
	}

	private boolean namesLambda(InvokeDynamicInsnNode insn) {
		for (Object argument : insn.bsmArgs) {
			if (argument instanceof Handle handle && CanonicalCode.lambda(platform, handle) != null) return true;
		}
		return false;
	}

	/**
	 * Names the lambdas a method makes. In a method the game has, each stands for one of the game's lambdas there, an equal
	 * one first, so that what others inject into those still runs. Elsewhere only an equal one that doesn't change is used.
	 * Where the inputs have paired the lambdas, one with the name of one of the game's is that one wherever it is made.
	 */
	private void pair(MethodNode method, MethodNode original, Alignment alignment, boolean itself) {
		List<AbstractInsnNode> now = Recipe.code(method);
		List<AbstractInsnNode> then = original == null ? List.of() : Recipe.code(original);
		List<MethodNode> theirs = original == null ? List.of() : References.withLambdas(game, original).stream().skip(1)
				.filter(other -> !kind.pairedLambdas() || !platforms.contains(other.name + other.desc)).toList();
		for (int i = 0; i < now.size(); i++) {
			if (!(now.get(i) instanceof InvokeDynamicInsnNode dynamic)) continue;
			for (int a = 0; a < dynamic.bsmArgs.length; a++) {
				if (!(dynamic.bsmArgs[a] instanceof Handle handle)) continue;
				MethodNode body = CanonicalCode.lambda(platform, handle);
				if (body == null || names.containsKey(body.name + body.desc)) continue;
				MethodNode aligned = alignment == null || alignment.original[i] < 0 ? null
						: lambda((InvokeDynamicInsnNode) then.get(alignment.original[i]), a);
				MethodNode named = kind.pairedLambdas() ? namesake(body) : null;
				MethodNode counterpart = named != null ? named : itself ? own(body, aligned, theirs) : reused(body, aligned);
				if (counterpart != null) {
					claimed.add(counterpart.name + counterpart.desc);
					names.put(body.name + body.desc, counterpart.name);
					if (!alike(counterpart, body)) waiting.add(() -> write(counterpart.name, counterpart, body, null));
				} else {
					String name = body.name;
					while (!taken.add(name)) name += "$";
					names.put(body.name + body.desc, name);
					String fresh = name;
					waiting.add(() -> write(fresh, aligned, body, null));
				}
			}
		}
	}

	private MethodNode lambda(InvokeDynamicInsnNode insn, int argument) {
		return argument < insn.bsmArgs.length && insn.bsmArgs[argument] instanceof Handle handle ? CanonicalCode.lambda(game, handle) : null;
	}

	/** The game's lambda that the inputs say a platform's one is, by its name, or null. */
	private MethodNode namesake(MethodNode body) {
		MethodNode named = originals.get(body.name + body.desc);
		return named != null && (named.access & Opcodes.ACC_SYNTHETIC) != 0 && fits(named, body) ? named : null;
	}

	/** The lambda of the same method of the game's that a platform's one takes the place of, or null. */
	private MethodNode own(MethodNode body, MethodNode aligned, List<MethodNode> theirs) {
		List<MethodNode> free = theirs.stream().filter(other -> fits(other, body)).toList();
		List<MethodNode> equal = free.stream().filter(other -> alike(other, body)).toList();
		if (!equal.isEmpty()) return equal.contains(aligned) ? aligned : equal.get(0);
		if (free.contains(aligned)) return aligned;
		return free.isEmpty() ? null : free.get(0);
	}

	/** The game's lambda that a method the game lacks can share, or null. */
	private MethodNode reused(MethodNode body, MethodNode aligned) {
		return aligned != null && fits(aligned, body) && !drafts.containsKey(aligned.name + aligned.desc) && alike(aligned, body) ? aligned : null;
	}

	private boolean fits(MethodNode theirs, MethodNode body) {
		return theirs.desc.equals(body.desc) && (theirs.access & Opcodes.ACC_STATIC) == (body.access & Opcodes.ACC_STATIC)
				&& !claimed.contains(theirs.name + theirs.desc);
	}

	private boolean alike(MethodNode theirs, MethodNode body) {
		return CanonicalCode.of(game, theirs).equals(CanonicalCode.of(platform, body));
	}

	private Handle renamed(Handle handle) {
		String name = handle.getOwner().equals(platform.name) ? names.get(handle.getName() + handle.getDesc()) : null;
		return name == null ? handle : new Handle(handle.getTag(), handle.getOwner(), name, handle.getDesc(), handle.isInterface());
	}
}
