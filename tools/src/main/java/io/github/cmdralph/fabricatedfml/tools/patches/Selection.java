package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.AnalyzerException;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.tools.CanonicalCode;
import io.github.cmdralph.fabricatedfml.tools.Links;
import io.github.cmdralph.fabricatedfml.tools.PlatformTweaks;
import io.github.cmdralph.fabricatedfml.tools.References;

/**
 * Which methods of one of the game's classes need a recipe. One that both games have needs one when its code differs and
 * the patch touched it, it uses something the game lacks or it asks a getter that the platform fills; other differences come
 * from compiling again. One only the patched class has needs one when the added members don't bring it.
 */
final class Selection {
	enum Kind {
		CHANGED, OVERRIDES, ADDED
	}

	/** @param original the game's method of the same name and descriptor, or null */
	record Picked(MethodNode method, MethodNode original, Kind kind) {
	}

	private final Games games;
	private final ClassNode game;
	private final ClassNode platform;
	private final PatchLines lines;
	private final List<LeftOut> leftOut;
	private final Map<String, MethodNode> originals = new HashMap<>();
	private final List<Picked> picked = new ArrayList<>();

	/** @param platform the patched class, with the names its recipes use */
	Selection(Games games, ClassNode game, ClassNode platform, PatchLines lines, List<LeftOut> leftOut) {
		this.games = games;
		this.game = game;
		this.platform = platform;
		this.lines = lines;
		this.leftOut = leftOut;
		game.methods.forEach(method -> originals.put(method.name + method.desc, method));
	}

	List<Picked> pick() throws AnalyzerException {
		List<MethodNode> bridges = new ArrayList<>();
		for (MethodNode method : platform.methods) {
			if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
			MethodNode original = originals.get(method.name + method.desc);
			if ((method.access & Opcodes.ACC_BRIDGE) != 0) {
				if (original == null && !brought(method)) bridges.add(method);
			} else if ((method.access & Opcodes.ACC_SYNTHETIC) == 0) {
				if (original != null) changed(method, original);
				else if (!brought(method)) added(method);
			}
		}
		// A bridge goes with what it forwards to: a method that gets a recipe, or one of the game's that it now has to be found by.
		for (MethodNode bridge : bridges) {
			if (forwards(bridge)) added(bridge);
		}
		return picked;
	}

	/** Whether the added members or our own code give the game this method. */
	private boolean brought(MethodNode method) {
		return games.members().of(game.name).contains(method.name + method.desc) || games.members().byHand().contains(key(method));
	}

	private String key(MethodNode method) {
		return game.name + "#" + method.name + method.desc;
	}

	private boolean forwards(MethodNode bridge) {
		for (AbstractInsnNode insn : bridge.instructions) {
			if (!(insn instanceof MethodInsnNode call) || !call.name.equals(bridge.name)) continue;
			return originals.containsKey(call.name + call.desc) || picked.stream()
					.anyMatch(one -> one.method().name.equals(call.name) && one.method().desc.equals(call.desc));
		}
		return false;
	}

	private void changed(MethodNode method, MethodNode original) throws AnalyzerException {
		if (CanonicalCode.of(game, original).equals(CanonicalCode.of(platform, method))) return;
		// One that has to be the platform's is, whatever tells it from the game's.
		boolean required = games.required(game.name).contains(method.name + method.desc);
		List<MethodNode> code = withLambdas(platform, method);
		if (!required && !lines.touches(lineNumbers(code)) && !lacks(code)) return;
		if ((original.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
			if (!brought(method)) leftOut.add(new LeftOut(key(method), LeftOut.Reason.ABSTRACT_IN_GAME, null));
		} else if ((original.access & Opcodes.ACC_STATIC) != (method.access & Opcodes.ACC_STATIC)) {
			leftOut.add(new LeftOut(key(method), LeftOut.Reason.STATIC_DIFFERS, null));
		} else if (required || !onlyValues(method, original)) {
			pick(method, original, Kind.CHANGED);
		}
	}

	private void added(MethodNode method) throws AnalyzerException {
		if (method.name.equals("<clinit>") && !games.required(game.name).contains("<clinit>()V") && onlyValues(method, null)) return;
		Kind kind = Kind.ADDED;
		if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0 && !method.name.startsWith("<")) {
			Set<String> above = new LinkedHashSet<>(games.platform().tweaked.supertypes(game.name));
			// A set in the order of insertion: what is found further up is appended while walking.
			List<String> waiting = new ArrayList<>(above);
			for (int i = 0; i < waiting.size(); i++) {
				String type = waiting.get(i);
				ClassIndex.ClassInfo info = games.platform().tweaked.get(type);
				if (info == null) continue;
				for (String further : games.platform().tweaked.supertypes(type)) {
					if (above.add(further)) waiting.add(further);
				}
				Integer access = info.methodAccess(method.name + method.desc);
				if (access == null || (access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0) continue;
				if ((access & Opcodes.ACC_FINAL) != 0) {
					leftOut.add(new LeftOut(key(method), LeftOut.Reason.FINAL_IN_SUPERCLASS, type));
					return;
				}
				if (games.platform().vanilla.containsKey(type + ".class")) kind = Kind.OVERRIDES;
			}
		}
		pick(method, null, kind);
	}

	private void pick(MethodNode method, MethodNode original, Kind kind) {
		if (games.rules().game(key(method))) leftOut.add(new LeftOut(key(method), LeftOut.Reason.GAME_RULE, null));
		else picked.add(new Picked(method, original, kind));
	}

	/** A method and the lambdas of its class that it makes, and theirs. */
	static List<MethodNode> withLambdas(ClassNode owner, MethodNode method) {
		List<MethodNode> methods = new ArrayList<>(List.of(method));
		for (int i = 0; i < methods.size(); i++) {
			for (AbstractInsnNode insn : methods.get(i).instructions) {
				if (!(insn instanceof InvokeDynamicInsnNode dynamic)) continue;
				for (Object argument : dynamic.bsmArgs) {
					MethodNode lambda = argument instanceof Handle handle ? CanonicalCode.lambda(owner, handle) : null;
					if (lambda != null && !methods.contains(lambda)) methods.add(lambda);
				}
			}
		}
		return methods;
	}

	private static Set<Integer> lineNumbers(List<MethodNode> code) {
		Set<Integer> numbers = new LinkedHashSet<>();
		for (MethodNode method : code) {
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof LineNumberNode number) numbers.add(number.line);
			}
		}
		return numbers;
	}

	/**
	 * Whether a method and its lambdas name something the game doesn't have, or has in another way. A lambda's own name
	 * doesn't count: the two compilers name them differently, and what is in its body is looked at here as well.
	 */
	private boolean lacks(List<MethodNode> code) {
		Set<String> lambdas = code.stream().skip(1).map(lambda -> lambda.name + lambda.desc).collect(Collectors.toSet());
		return code.stream().flatMap(method -> References.of(method).stream())
				.filter(reference -> !reference.owner().equals(platform.name) || !lambdas.contains(reference.name() + reference.desc()))
				.anyMatch(this::lacks);
	}

	private boolean lacks(References.Reference reference) {
		String owner = reference.owner();
		if (owner.startsWith("[")) return false;
		if (owner.startsWith("net/neoforged/")) return true;
		if (!PlatformTweaks.TWEAKABLE.test(owner)) return false;
		ClassIndex.ClassInfo info = games.vanilla().get(owner);
		if (info == null) return true;
		String name = reference.name();
		if (name == null) return false;
		boolean method = reference.desc().startsWith("(");
		String member = name + (method ? "" : ":") + reference.desc();
		if (method && games.platform().getters.contains(owner + "." + member)) return true;
		if (name.equals("<init>")) return !info.methods().containsKey(member);
		ClassIndex.Resolution resolution = method ? games.vanilla().resolveMethod(owner, member) : games.vanilla().resolveField(owner, member);
		if (resolution != ClassIndex.Resolution.UNKNOWN) return resolution == ClassIndex.Resolution.MISSING;
		String declarer = Links.declarer(games.platform().patchedGame, owner, member);
		return declarer != null && PlatformTweaks.TWEAKABLE.test(declarer);
	}

	/**
	 * Whether all a constructor or static initialiser gains is the first values of added fields, which the added members
	 * give in place: without them it reads as the game's.
	 *
	 * @param original the game's method, or null for a static initialiser the game doesn't have
	 */
	private boolean onlyValues(MethodNode method, MethodNode original) throws AnalyzerException {
		if (!method.name.startsWith("<")) return false;
		MethodNode rest = FieldStores.without(game.name, method, games.members().of(game.name));
		if (rest == null) return false;
		if (original != null) return CanonicalCode.of(game, original).equals(CanonicalCode.of(platform, rest));
		List<AbstractInsnNode> left = new ArrayList<>();
		rest.instructions.forEach(insn -> {
			if (insn.getOpcode() >= 0) left.add(insn);
		});
		return left.size() == 1 && left.get(0).getOpcode() == Opcodes.RETURN;
	}
}
