package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.patch.Recipe;

/**
 * Which instruction of the game's methods each of a platform's method can be copied from. The first source is the method
 * itself or the one most of it is from, aligned as a whole; what is left is looked for as runs in all the sources. No
 * instruction of a source is used twice, so that a jump to it has one place to lead to.
 *
 * @param source which source, or -1
 * @param index  which of its instructions
 */
record Matching(int[] source, int[] index) {
	/**
	 * @param sources the game's methods to copy from
	 * @param primary the alignment with the first of them, or null when there is none to align with
	 * @param written what is never copied
	 * @param atLeast the shortest run worth copying from elsewhere
	 * @param inOrder whether the first source is only copied from in its own order
	 */
	static Matching of(List<MethodNode> sources, Alignment primary, MethodNode platform, Function<Handle, String> sourceLambda,
			Function<Handle, String> platformLambda, Predicate<AbstractInsnNode> written, int atLeast, boolean inOrder) {
		List<AbstractInsnNode> code = Recipe.code(platform);
		int[] source = new int[code.size()];
		int[] index = new int[code.size()];
		Arrays.fill(source, -1);
		Arrays.fill(index, -1);
		boolean[][] used = new boolean[sources.size()][];
		for (int s = 0; s < used.length; s++) used[s] = new boolean[Recipe.code(sources.get(s)).size()];
		if (primary != null) {
			for (int i = 0; i < code.size(); i++) {
				int from = primary.original[i];
				if (from < 0 || written.test(code.get(i))) continue;
				source[i] = 0;
				index[i] = from;
				used[0][from] = true;
			}
		}
		// The alignment keeps the order; runs found afterwards needn't.
		if (inOrder) Arrays.fill(used[0], true);

		Map<String, Integer> tokens = new HashMap<>();
		int[] wanted = new int[code.size()];
		for (int i = 0; i < wanted.length; i++) {
			// What is never copied gets a token nothing else has.
			wanted[i] = written.test(code.get(i)) ? -1 - i : id(tokens, Alignment.operands(code.get(i), platformLambda));
		}
		int[][] offered = new int[sources.size()][];
		for (int s = 0; s < offered.length; s++) {
			List<AbstractInsnNode> other = Recipe.code(sources.get(s));
			offered[s] = new int[other.size()];
			for (int j = 0; j < other.size(); j++) offered[s][j] = id(tokens, Alignment.operands(other.get(j), sourceLambda));
		}

		// Each run of instructions without a source yet, the longest match first and then what is left on its sides.
		Deque<int[]> runs = new ArrayDeque<>();
		for (int start = 0, end = 0; start < code.size(); start = end + 1) {
			end = start;
			while (end < code.size() && source[end] < 0) end++;
			if (end - start >= atLeast) runs.add(new int[] {start, end});
		}
		while (!runs.isEmpty()) {
			int[] run = runs.pop();
			int[] found = longest(wanted, run[0], run[1], offered, used);
			if (found == null || found[0] < atLeast) continue;
			int length = found[0];
			for (int k = 0; k < length; k++) {
				source[found[1] + k] = found[2];
				index[found[1] + k] = found[3] + k;
				used[found[2]][found[3] + k] = true;
			}
			if (found[1] - run[0] >= atLeast) runs.add(new int[] {run[0], found[1]});
			if (run[1] - found[1] - length >= atLeast) runs.add(new int[] {found[1] + length, run[1]});
		}
		return new Matching(source, index);
	}

	private static int id(Map<String, Integer> tokens, String token) {
		return tokens.computeIfAbsent(token, key -> tokens.size());
	}

	/** The longest run of both: its length, where it starts in the wanted, which source and where there; or null. */
	private static int[] longest(int[] wanted, int from, int to, int[][] offered, boolean[][] used) {
		int[] best = null;
		int[] ending = new int[to - from];
		for (int s = 0; s < offered.length; s++) {
			Arrays.fill(ending, 0);
			for (int j = 0; j < offered[s].length; j++) {
				// Backwards, so that each cell still sees the one before it of the last row.
				for (int i = to - from - 1; i >= 0; i--) {
					ending[i] = !used[s][j] && wanted[from + i] == offered[s][j] ? (i > 0 ? ending[i - 1] : 0) + 1 : 0;
					if (ending[i] > 0 && (best == null || ending[i] > best[0])) {
						best = new int[] {ending[i], from + i - ending[i] + 1, s, j - ending[i] + 1};
					}
				}
			}
		}
		return best;
	}
}
