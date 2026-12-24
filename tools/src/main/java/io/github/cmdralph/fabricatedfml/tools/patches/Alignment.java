package io.github.cmdralph.fabricatedfml.tools.patches;

import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;

import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.patch.Recipe;

/** The longest common run of instructions of two methods, and which of the one each of the other is. */
final class Alignment {
	private static final long MAX_CELLS = 60_000_000;

	/** The game's instruction for each of the platform's, or -1. */
	final int[] original;
	final int matched;

	private Alignment(int[] original, int matched) {
		this.original = original;
		this.matched = matched;
	}

	/**
	 * @param lambda what a handle to a lambda reads as, so that those that only differ in name are one
	 * @param named  whether both call their local variables the same, else they are told apart by what they are
	 */
	static Alignment of(MethodNode before, Function<Handle, String> lambdaBefore, MethodNode after, Function<Handle, String> lambdaAfter,
			boolean named) {
		if (named) {
			return common(tokens(before, lambdaBefore, names(before)), tokens(after, lambdaAfter, names(after)));
		}
		// Once without telling variables apart, to see which stands where which does; then as those pairs say.
		Alignment rough = common(tokens(before, lambdaBefore, at -> ""), tokens(after, lambdaAfter, at -> ""));
		VariablePairs pairs = VariablePairs.of(before, after, rough.original);
		return common(tokens(before, lambdaBefore, pairs::games), tokens(after, lambdaAfter, pairs::platforms));
	}

	private static Alignment common(String[] one, String[] other) {
		int[] original = new int[other.length];
		Arrays.fill(original, -1);
		int start = 0;
		while (start < one.length && start < other.length && one[start].equals(other[start])) original[start] = start++;
		int end = 0;
		while (end < one.length - start && end < other.length - start && one[one.length - 1 - end].equals(other[other.length - 1 - end])) {
			original[other.length - 1 - end] = one.length - 1 - end;
			end++;
		}
		int rows = one.length - start - end;
		int columns = other.length - start - end;
		int matched = start + end;
		if (rows > 0 && columns > 0 && (long) rows * columns <= MAX_CELLS) {
			int[][] longest = new int[rows + 1][columns + 1];
			for (int i = rows - 1; i >= 0; i--) {
				for (int j = columns - 1; j >= 0; j--) {
					longest[i][j] = one[start + i].equals(other[start + j]) ? longest[i + 1][j + 1] + 1 : Math.max(longest[i + 1][j], longest[i][j + 1]);
				}
			}
			matched += longest[0][0];
			for (int i = 0, j = 0; i < rows && j < columns;) {
				if (one[start + i].equals(other[start + j])) original[start + j++] = start + i++;
				else if (longest[i][j + 1] >= longest[i + 1][j]) j++;
				else i++;
			}
		}
		return new Alignment(original, matched);
	}

	/** The name of each instruction's local variable, by the instruction's place in the code. */
	private static IntFunction<String> names(MethodNode method) {
		List<AbstractInsnNode> code = Recipe.code(method);
		return at -> variable(method, code.get(at));
	}

	/** @param variable what tells the local variable of an instruction, by its place in the code, from others */
	private static String[] tokens(MethodNode method, Function<Handle, String> lambda, IntFunction<String> variable) {
		List<AbstractInsnNode> code = Recipe.code(method);
		String[] tokens = new String[code.size()];
		for (int i = 0; i < tokens.length; i++) {
			AbstractInsnNode insn = code.get(i);
			boolean local = insn instanceof VarInsnNode || insn instanceof IincInsnNode;
			tokens[i] = local ? operands(insn, lambda) + variable.apply(i) : operands(insn, lambda);
		}
		return tokens;
	}

	/** An instruction with what it works on, except for local variables and where a jump leads. */
	static String operands(AbstractInsnNode insn, Function<Handle, String> lambda) {
		int opcode = insn.getOpcode();
		if (insn instanceof VarInsnNode || insn instanceof JumpInsnNode) return String.valueOf(opcode);
		if (insn instanceof IincInsnNode iinc) return opcode + " " + iinc.incr;
		if (insn instanceof IntInsnNode value) return opcode + " " + value.operand;
		if (insn instanceof TypeInsnNode type) return opcode + " " + type.desc;
		if (insn instanceof FieldInsnNode field) return opcode + " " + field.owner + "." + field.name + ":" + field.desc;
		if (insn instanceof MethodInsnNode call) return opcode + " " + call.owner + "." + call.name + call.desc + call.itf;
		if (insn instanceof LdcInsnNode ldc) return opcode + " " + ldc.cst.getClass().getSimpleName() + " " + ldc.cst;
		if (insn instanceof MultiANewArrayInsnNode array) return opcode + " " + array.desc + " " + array.dims;
		if (insn instanceof TableSwitchInsnNode table) return opcode + " " + table.min + " " + table.max;
		if (insn instanceof LookupSwitchInsnNode lookup) return opcode + " " + lookup.keys;
		if (insn instanceof InvokeDynamicInsnNode dynamic) {
			StringBuilder text = new StringBuilder().append(opcode).append(' ').append(dynamic.name).append(dynamic.desc).append(' ').append(dynamic.bsm);
			for (Object argument : dynamic.bsmArgs) {
				text.append(' ').append(argument.getClass().getSimpleName()).append(' ').append(argument instanceof Handle handle ? lambda.apply(handle) : argument);
			}
			return text.toString();
		}
		return String.valueOf(opcode);
	}

	/** The name of an instruction's local variable, if its method's table has one. */
	private static String variable(MethodNode method, AbstractInsnNode insn) {
		int slot = insn instanceof VarInsnNode var ? var.var : ((IincInsnNode) insn).var;
		if (method.localVariables == null) return "";
		int at = method.instructions.indexOf(insn);
		for (LocalVariableNode variable : method.localVariables) {
			// A variable's range starts behind the instruction that stores it first.
			if (variable.index == slot && at >= method.instructions.indexOf(variable.start) - 2 && at < method.instructions.indexOf(variable.end)) {
				return " " + variable.name;
			}
		}
		return "";
	}

	/** The share of the platform's instructions that are the game's. */
	double share() {
		return original.length == 0 ? 0 : (double) matched / original.length;
	}
}
