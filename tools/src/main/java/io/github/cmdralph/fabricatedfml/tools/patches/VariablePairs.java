package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.patch.Recipe;

/**
 * Which of the game's local variables each of the platform's is, where the two games don't call them the same: by what
 * they are. A parameter of a method with the same parameters is the one at its position. The others are the one whose
 * reads and writes are where theirs are, among those of their type.
 */
final class VariablePairs {
	/** A variable as its table has it, or what a slot holds where the table says nothing. */
	private record Variable(int slot, LocalVariableNode entry) {
		@Override
		public boolean equals(Object other) {
			return other instanceof Variable variable && variable.slot == slot && variable.entry == entry;
		}

		@Override
		public int hashCode() {
			return slot * 31 + System.identityHashCode(entry);
		}

		/** Whether two can hold the same value, as far as their tables say. */
		private boolean typed(Variable other) {
			return entry == null || other.entry == null || entry.desc.equals(other.entry.desc);
		}
	}

	private final Variable[] before;
	private final Variable[] after;
	/** The number of each of the game's variables. */
	private final Map<Variable, Integer> numbers = new LinkedHashMap<>();
	private final Map<Variable, Variable> pairs = new HashMap<>();

	private VariablePairs(MethodNode game, MethodNode platform) {
		before = variables(game);
		after = variables(platform);
		for (Variable variable : before) {
			if (variable != null) numbers.putIfAbsent(variable, numbers.size());
		}
	}

	/** @param aligned the game's instruction for each of the platform's, or -1, found without telling variables apart */
	static VariablePairs of(MethodNode game, MethodNode platform, int[] aligned) {
		VariablePairs pairs = new VariablePairs(game, platform);
		Set<Variable> taken = new HashSet<>();
		if (game.desc.equals(platform.desc)) pairs.parameters(platform, taken);
		// How often one stands where the other does, in the order of the platform's first use of them.
		Map<Variable, Map<Variable, Integer>> together = new LinkedHashMap<>();
		for (int i = 0; i < aligned.length; i++) {
			Variable own = pairs.after[i];
			Variable games = aligned[i] < 0 ? null : pairs.before[aligned[i]];
			if (own != null && games != null && own.typed(games)) {
				together.computeIfAbsent(own, key -> new LinkedHashMap<>()).merge(games, 1, Integer::sum);
			}
		}
		record Vote(Variable own, Variable games, int count) {
		}
		List<Vote> votes = new ArrayList<>();
		together.forEach((own, games) -> games.forEach((variable, count) -> votes.add(new Vote(own, variable, count))));
		// A stable sort: of two that stand together as often, the one used first goes first.
		votes.sort((one, other) -> Integer.compare(other.count(), one.count()));
		for (Vote vote : votes) {
			if (!pairs.pairs.containsKey(vote.own()) && taken.add(vote.games())) pairs.pairs.put(vote.own(), vote.games());
		}
		return pairs;
	}

	private void parameters(MethodNode platform, Set<Variable> taken) {
		int size = (Type.getArgumentsAndReturnSizes(platform.desc) >> 2) - ((platform.access & Opcodes.ACC_STATIC) != 0 ? 1 : 0);
		Map<Integer, Variable> games = new HashMap<>();
		// A parameter is the variable its slot holds first.
		for (Variable variable : before) {
			if (variable != null && variable.slot() < size) games.putIfAbsent(variable.slot(), variable);
		}
		for (Variable variable : after) {
			if (variable == null || variable.slot() >= size || pairs.containsKey(variable)) continue;
			Variable same = games.get(variable.slot());
			if (same != null && variable.typed(same) && taken.add(same)) pairs.put(variable, same);
		}
	}

	/** What stands for the variable of one of the game's instructions, so that only its pair reads the same. */
	String games(int insn) {
		Variable variable = before[insn];
		return variable == null ? "" : " " + numbers.get(variable);
	}

	/** The same for one of the platform's; one that has no pair reads as nothing of the game's. */
	String platforms(int insn) {
		Variable variable = after[insn];
		if (variable == null) return "";
		Variable same = pairs.get(variable);
		return same == null ? " own" : " " + numbers.get(same);
	}

	/** The variable of each instruction, or null where it has none. */
	private static Variable[] variables(MethodNode method) {
		List<AbstractInsnNode> code = Recipe.code(method);
		Map<LabelNode, Integer> places = new IdentityHashMap<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof LabelNode label) places.put(label, method.instructions.indexOf(label));
		}
		Variable[] variables = new Variable[code.size()];
		for (int i = 0; i < variables.length; i++) {
			AbstractInsnNode insn = code.get(i);
			int slot = insn instanceof VarInsnNode var ? var.var : insn instanceof IincInsnNode iinc ? iinc.var : -1;
			if (slot < 0) continue;
			variables[i] = new Variable(slot, entry(method, places, method.instructions.indexOf(insn), slot));
		}
		return variables;
	}

	/** The table's entry for a slot at a place, or null. */
	private static LocalVariableNode entry(MethodNode method, Map<LabelNode, Integer> places, int at, int slot) {
		if (method.localVariables == null) return null;
		for (LocalVariableNode variable : method.localVariables) {
			// A variable's range starts behind the instruction that stores it first.
			if (variable.index == slot && at >= places.get(variable.start) - 2 && at < places.get(variable.end)) return variable;
		}
		return null;
	}
}
