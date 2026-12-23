package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

/**
 * What the platform's version of a method no longer does with the game's own fields: put a value in one, or read it. Code
 * of the game's that reads a field finds nothing there once the hook that filled it is in, unless it has its hook too.
 */
final class GameFields {
	/** How many calls away the platform's version is still looked at, where it may have moved what the game's does itself. */
	private static final int DEPTH = 2;

	/** The fields a method reads, and those it puts more than a constant in, each as {@code class.name:desc}. */
	private static final class Uses {
		private final Set<String> reads = new HashSet<>();
		private final Set<String> values = new HashSet<>();
	}

	/**
	 * @param emptied the fields the game's version puts a value in and the platform's doesn't
	 * @param left    the fields the game's version reads and the platform's doesn't
	 */
	record Moved(Set<String> emptied, Set<String> left) {
	}

	private GameFields() {
	}

	/** @param method the platform's version of a method the game has too */
	static Moved of(Game game, ClassNode owner, MethodNode method) {
		ClassNode before = game.vanillaNode(owner.name);
		MethodNode original = before.methods.stream().filter(one -> one.name.equals(method.name) && one.desc.equals(method.desc))
				.findFirst().orElse(null);
		if (original == null) return new Moved(Set.of(), Set.of());
		Uses then = new Uses();
		for (Refs.Body body : Refs.bodies(before, original, name -> null)) read(game, body, then);
		Uses now = followed(game, owner, method);
		then.values.removeAll(now.values);
		then.reads.removeAll(now.reads);
		return new Moved(then.values, then.reads);
	}

	/** What the platform's version does, with what it calls of its own class, of those above it and of what is added. */
	private static Uses followed(Game game, ClassNode owner, MethodNode method) {
		Uses uses = new Uses();
		Set<MethodNode> entered = new HashSet<>(List.of(method));
		Deque<Refs.Body> queue = new ArrayDeque<>(List.of(new Refs.Body(owner, method)));
		for (int depth = 0; depth <= DEPTH && !queue.isEmpty(); depth++) {
			Deque<Refs.Body> next = new ArrayDeque<>();
			for (Refs.Body called : queue) {
				for (Refs.Body body : Refs.bodies(called.owner(), called.method(), game::addedAnonymous)) {
					read(game, body, uses);
					follow(game, owner.name, body.method(), entered, next);
				}
			}
			queue = next;
		}
		return uses;
	}

	private static void follow(Game game, String owner, MethodNode method, Set<MethodNode> entered, Deque<Refs.Body> next) {
		Set<String> made = new HashSet<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.NEW) made.add(type.desc);
			if (!(insn instanceof MethodInsnNode call)) continue;
			// The constructor of an object it makes fills that one.
			if (call.name.equals("<init>") && made.contains(call.owner)) continue;
			Ref ref = new Ref(call.getOpcode(), call.owner, call.name, call.desc);
			String declarer = game.declarer(ref);
			if (declarer == null || !game.isGame(declarer) || !game.isAdded(ref) && !game.isBelow(owner, declarer)) continue;
			MethodNode called = game.method(declarer, call.name, call.desc);
			if (called != null && entered.add(called)) next.add(new Refs.Body(game.node(declarer), called));
		}
	}

	private static void read(Game game, Refs.Body body, Uses uses) {
		AbstractInsnNode[] code = body.method().instructions.toArray();
		Frame<SourceValue>[] frames = null;
		for (int i = 0; i < code.length; i++) {
			if (!(code[i] instanceof FieldInsnNode field)) continue;
			String declarer = game.vanillaDeclarer(field.owner, field.name + ":" + field.desc);
			if (declarer == null) continue;
			String name = declarer + "." + field.name + ":" + field.desc;
			if (field.getOpcode() == Opcodes.GETFIELD || field.getOpcode() == Opcodes.GETSTATIC) {
				uses.reads.add(name);
				continue;
			}
			if (frames == null) frames = values(body);
			// No frame: the code is never reached.
			if (frames[i] != null && !isConstant(frames[i].getStack(frames[i].getStackSize() - 1))) uses.values.add(name);
		}
	}

	private static Frame<SourceValue>[] values(Refs.Body body) {
		try {
			return new Analyzer<>(new SourceInterpreter()).analyze(body.owner().name, body.method());
		} catch (AnalyzerException e) {
			// The build's own inputs are classes a compiler made.
			throw new IllegalStateException("Can't follow the values of " + body.owner().name + "#" + body.method().name + body.method().desc, e);
		}
	}

	/** Whether a value is one the code writes out, null among them, whichever way it went. */
	private static boolean isConstant(SourceValue value) {
		return !value.insns.isEmpty() && value.insns.stream().allMatch(insn -> {
			int opcode = insn.getOpcode();
			return opcode >= Opcodes.ACONST_NULL && opcode <= Opcodes.LDC;
		});
	}
}
