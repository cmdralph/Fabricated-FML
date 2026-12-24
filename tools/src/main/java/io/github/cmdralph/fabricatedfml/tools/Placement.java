package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.Frame;

import io.github.cmdralph.fabricatedfml.core.patch.Recipe;
import io.github.cmdralph.fabricatedfml.tools.patches.MethodRecipes;

/**
 * Finds where one of the game's methods has to give a field the value that the platform's gives it: at the place between
 * the game's instructions that the platform's method has it at, found by aligning the two. Where there is no such place,
 * as when the platform's constructor hands over to another one, the value goes right after the constructor's own call.
 */
final class Placement {
	/**
	 * @param before   the game's instruction the code goes in front of, counting real instructions
	 * @param atTarget whether jumps that lead to that instruction run the code too, so it goes behind its labels; else it
	 *                 goes right behind the instruction before it
	 * @param aligned  whether this is the platform's own place
	 */
	record Place(int before, boolean atTarget, boolean aligned) {
	}

	/** A place, or why there is none. */
	record Result(Place place, String why) {
		static Result at(Place place) {
			return new Result(place, null);
		}

		static Result nowhere(String why) {
			return new Result(null, why);
		}
	}

	private final ClassNode game;
	private final ClassNode patched;
	private final boolean named;
	private final Map<MethodNode, int[]> alignments = new IdentityHashMap<>();

	/**
	 * @param game    the game's class, with its code
	 * @param patched the platform's
	 * @param named   whether both call their local variables the same
	 */
	Placement(ClassNode game, ClassNode patched, boolean named) {
		this.game = game;
		this.patched = patched;
		this.named = named;
	}

	/**
	 * @param target the game's constructor or static initialiser; null for a static initialiser the game doesn't have
	 * @param use    what the field gets there
	 */
	Result place(MethodNode target, FieldValues.Use use) {
		if (target == null) return Result.at(new Place(0, false, true));
		List<AbstractInsnNode> code = Recipe.code(target);
		boolean constructor = target.name.equals("<init>");
		int first = constructor ? code.indexOf(References.constructorCall(target)) + 1 : 0;
		Place place = use.aligned() ? aligned(target, code, first, use) : null;
		if (place == null) {
			if (!constructor) return Result.nowhere("the game's static initialiser has no place for it");
			place = new Place(first, false, false);
		}
		String why = unready(target, code, place, use.value());
		return why == null ? Result.at(place) : Result.nowhere(why);
	}

	/** The platform's place in the game's method, or null where the two have none in common. */
	private Place aligned(MethodNode target, List<AbstractInsnNode> code, int first, FieldValues.Use use) {
		MethodNode source = use.source();
		List<AbstractInsnNode> theirs = Recipe.code(source);
		int[] match = alignments.computeIfAbsent(source, method -> runs(MethodRecipes.align(game, target, patched, method, named)));
		int put = theirs.indexOf(use.put());
		int start = theirs.indexOf(use.value().get(0)) - (use.put().getOpcode() == Opcodes.PUTFIELD ? 1 : 0);
		BitSet added = addedStatements(source, theirs);
		int low = -1;
		for (int i = 0; i < start; i++) {
			if (match[i] >= 0 && !added.get(i)) low = Math.max(low, match[i]);
		}
		int high = code.size();
		for (int i = put + 1; i < theirs.size(); i++) {
			if (match[i] >= 0 && !added.get(i)) {
				high = match[i];
				break;
			}
		}
		Frame<?>[] frames = frames(target);
		boolean atTarget = isTarget(source, theirs.get(start));
		for (int before = atTarget ? high : Math.max(low + 1, first); before <= high && before < code.size(); before++) {
			if (before < first) continue;
			Frame<?> frame = frames[target.instructions.indexOf(code.get(before))];
			boolean fallsIn = atTarget || before == 0 || fallsThrough(code.get(before - 1));
			Place place = new Place(before, atTarget, true);
			if (frame != null && frame.getStackSize() == 0 && fallsIn && !skippable(target, place)) return place;
		}
		return null;
	}

	/**
	 * Drops the matches that stand alone. An instruction as common as a constant of zero may be matched to one in other
	 * code, and would say the wrong thing about where the two methods are the same.
	 */
	private static int[] runs(int[] match) {
		int[] runs = new int[match.length];
		for (int i = 0; i < match.length; i++) {
			boolean run = match[i] >= 0 && (i > 0 && match[i - 1] == match[i] - 1 || i + 1 < match.length && match[i + 1] == match[i] + 1);
			runs[i] = run ? match[i] : -1;
		}
		return runs;
	}

	/** The instructions of the statements that give the platform's own fields values: none of them are the game's. */
	private BitSet addedStatements(MethodNode source, List<AbstractInsnNode> code) {
		BitSet added = new BitSet();
		for (int i = 0; i < code.size(); i++) {
			if (!(code.get(i) instanceof FieldInsnNode put) || put.getOpcode() != Opcodes.PUTFIELD && put.getOpcode() != Opcodes.PUTSTATIC
					|| !put.owner.equals(patched.name) || game.fields.stream().anyMatch(field -> field.name.equals(put.name))) {
				continue;
			}
			List<AbstractInsnNode> value = Expression.of(patched, source, put, true);
			int start = value == null || value.isEmpty() ? i : code.indexOf(value.get(0)) - (put.getOpcode() == Opcodes.PUTFIELD ? 1 : 0);
			added.set(start, i + 1);
		}
		return added;
	}

	private Frame<?>[] frames(MethodNode method) {
		try {
			return new Analyzer<>(new BasicInterpreter()).analyze(game.name, method);
		} catch (AnalyzerException e) {
			throw new IllegalStateException("The game's " + game.name + "." + method.name + method.desc + " can't be analysed", e);
		}
	}

	private static boolean fallsThrough(AbstractInsnNode insn) {
		int opcode = insn.getOpcode();
		return opcode != Opcodes.GOTO && opcode != Opcodes.ATHROW && opcode != Opcodes.TABLESWITCH && opcode != Opcodes.LOOKUPSWITCH
				&& !(opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN);
	}

	/** Whether a jump leads to the labels between an instruction and the one before it. */
	private static boolean isTarget(MethodNode method, AbstractInsnNode insn) {
		List<AbstractInsnNode> labels = new ArrayList<>();
		for (AbstractInsnNode before = insn.getPrevious(); before != null && before.getOpcode() < 0; before = before.getPrevious()) {
			if (before instanceof LabelNode) labels.add(before);
		}
		for (AbstractInsnNode other : method.instructions) {
			if (targets(other).stream().anyMatch(labels::contains)) return true;
		}
		return false;
	}

	private static List<LabelNode> targets(AbstractInsnNode insn) {
		List<LabelNode> targets = new ArrayList<>();
		if (insn instanceof JumpInsnNode jump) {
			targets.add(jump.label);
		} else if (insn instanceof TableSwitchInsnNode table) {
			targets.addAll(table.labels);
			targets.add(table.dflt);
		} else if (insn instanceof LookupSwitchInsnNode lookup) {
			targets.addAll(lookup.labels);
			targets.add(lookup.dflt);
		}
		return targets;
	}

	/** Whether code at this place could be jumped over, or run again by a jump back. */
	private static boolean skippable(MethodNode method, Place place) {
		Map<AbstractInsnNode, Integer> positions = new IdentityHashMap<>();
		int at = 0;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof LabelNode) positions.put(insn, at);
			else if (insn.getOpcode() >= 0) at++;
		}
		int from = 0;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn.getOpcode() < 0) continue;
			for (LabelNode label : targets(insn)) {
				int to = positions.get(label);
				if (from < place.before ? to > place.before || to == place.before && !place.atTarget : to <= place.before) return true;
			}
			from++;
		}
		return false;
	}

	/** Why the value would not be what the platform computes there, or null. */
	private String unready(MethodNode target, List<AbstractInsnNode> code, Place place, List<AbstractInsnNode> value) {
		for (AbstractInsnNode insn : value) {
			if (insn instanceof FieldInsnNode read && (read.getOpcode() == Opcodes.GETFIELD || read.getOpcode() == Opcodes.GETSTATIC)
					&& read.owner.equals(game.name) && setOnlyFrom(code, read, place.before)) {
				return "it reads " + read.name + ", which " + target.name + target.desc + " sets later";
			}
			// Behind the platform's back, a method of the object may find fields that aren't set yet.
			if (!place.aligned && insn instanceof MethodInsnNode call && call.getOpcode() != Opcodes.INVOKESTATIC && !call.name.equals("<init>")
					&& call.owner.equals(game.name) && target.name.equals("<init>")) {
				return "it calls " + call.name + " before " + target.desc + " has set the object up";
			}
			if (insn instanceof VarInsnNode load && load.var > 0 && code.subList(0, place.before).stream().anyMatch(other -> writes(other, load.var))) {
				return "it needs a parameter that " + target.name + target.desc + " has changed by then";
			}
		}
		return null;
	}

	private boolean setOnlyFrom(List<AbstractInsnNode> code, FieldInsnNode read, int before) {
		boolean later = false;
		for (int i = 0; i < code.size(); i++) {
			if (code.get(i) instanceof FieldInsnNode put && (put.getOpcode() == Opcodes.PUTFIELD || put.getOpcode() == Opcodes.PUTSTATIC)
					&& put.owner.equals(read.owner) && put.name.equals(read.name) && put.desc.equals(read.desc)) {
				if (i < before) return false;
				later = true;
			}
		}
		return later;
	}

	private static boolean writes(AbstractInsnNode insn, int slot) {
		return insn instanceof VarInsnNode store && store.getOpcode() >= Opcodes.ISTORE && store.getOpcode() <= Opcodes.ASTORE && store.var == slot
				|| insn instanceof IincInsnNode add && add.var == slot;
	}
}
