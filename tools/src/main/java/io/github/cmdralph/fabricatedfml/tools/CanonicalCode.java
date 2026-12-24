package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * A method's code as a list of tokens that two compilations of the same source agree on. The platform's classes are
 * recompiled from decompiled source, so the code is read along its control flow: jumps are followed rather than listed, a
 * condition and its opposite are one, short returns are repeated where they are shared, casts are left out, variables are
 * told apart by what goes into them rather than by their slot, a switch over an enum is read by its constants, the numbers
 * of anonymous classes don't count, and a lambda's body stands where the lambda is made. Debug information never counts.
 */
public final class CanonicalCode {
	private static final int SHORT_TAIL = 3;
	private static final Pattern ANONYMOUS = Pattern.compile("\\$\\d+");

	private final ClassNode owner;
	private final MethodNode method;
	/** The variable of each load and store, or null when the tokens are without them. */
	private final Map<AbstractInsnNode, Object> variables;
	/** The class that holds a switch's table, by name; it answers null where that isn't known. */
	private final Function<String, ClassNode> tables;
	private final Set<String> open;
	private final List<String> out = new ArrayList<>();
	private final Map<Object, Integer> numbers = new HashMap<>();
	private final AbstractInsnNode[] code;
	private final Map<LabelNode, Integer> labels = new HashMap<>();
	private final Map<Integer, Integer> emitted = new HashMap<>();
	/** The reads of a switch table whose numbers are known to mean these constants, and the constants by the switch. */
	private final Set<AbstractInsnNode> tableReads = new HashSet<>();
	private final Map<AbstractInsnNode, Map<Integer, String>> constants = new HashMap<>();
	/** The instructions that read as nothing anyone else has; null when all are read, and lambdas into their makers. */
	private Predicate<AbstractInsnNode> hidden;

	private CanonicalCode(ClassNode owner, MethodNode method, boolean locals, Function<String, ClassNode> tables, Set<String> open) {
		this.owner = owner;
		this.method = method;
		this.variables = locals ? LocalVariables.of(owner.name, method) : null;
		this.tables = tables;
		this.open = open;
		List<AbstractInsnNode> real = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof LabelNode label) labels.put(label, real.size());
			else if (insn.getOpcode() >= 0 && insn.getOpcode() != Opcodes.NOP && insn.getOpcode() != Opcodes.CHECKCAST) real.add(insn);
		}
		code = real.toArray(AbstractInsnNode[]::new);
		for (int at = 0; at < code.length; at++) {
			if (code[at] instanceof TableSwitchInsnNode || code[at] instanceof LookupSwitchInsnNode) findConstants(at);
		}
	}

	/** The tokens, with local variables numbered in the order the code uses them. */
	public static List<String> of(ClassNode owner, MethodNode method) {
		return of(owner, method, name -> null);
	}

	/**
	 * As {@link #of(ClassNode, MethodNode)}, with the cases of a switch over an enum told apart by their constants, so that
	 * the order in which a compiler numbered them doesn't count.
	 *
	 * @param tables the class that holds a switch's table, by the name the code reads it under, or null
	 */
	public static List<String> of(ClassNode owner, MethodNode method, Function<String, ClassNode> tables) {
		return new CanonicalCode(owner, method, true, tables, new HashSet<>()).read();
	}

	/** The tokens without local variables, so that code moved between methods still reads the same. */
	static List<String> withoutLocals(ClassNode owner, MethodNode method) {
		return new CanonicalCode(owner, method, false, name -> null, new HashSet<>()).read();
	}

	/**
	 * The tokens without local variables of the instructions a recipe writes: each copied one reads as a token no other
	 * method has, so no run of code goes over it. Lambdas aren't read into the method: theirs are recipes of their own.
	 */
	public static List<String> written(ClassNode owner, MethodNode method, Predicate<AbstractInsnNode> copied) {
		CanonicalCode code = new CanonicalCode(owner, method, false, name -> null, new HashSet<>());
		code.hidden = copied;
		return code.read();
	}

	/**
	 * Puts a token for how the code goes on. After a hidden instruction it says nothing about what is written: else the many
	 * handlers of one block would read as code.
	 */
	private void mark(String token) {
		out.add(hidden != null && !out.isEmpty() && out.get(out.size() - 1).startsWith("copy ") ? "copy " + out.size() : token);
	}

	/** Puts the token of a hidden instruction and says so; false for any other. */
	private boolean hide(AbstractInsnNode insn) {
		if (hidden == null || !hidden.test(insn)) return false;
		out.add("copy " + out.size());
		return true;
	}

	private List<String> read() {
		open.add(method.name + method.desc);
		walk(0);
		List<TryCatchBlockNode> handlers = new ArrayList<>(method.tryCatchBlocks);
		handlers.sort(Comparator.comparing((TryCatchBlockNode block) -> emitted.getOrDefault(resolve(labels.get(block.start)), Integer.MAX_VALUE))
				.thenComparing(block -> String.valueOf(block.type)));
		for (TryCatchBlockNode block : handlers) {
			mark("catch " + name(String.valueOf(block.type)));
			walk(labels.get(block.handler));
		}
		open.remove(method.name + method.desc);
		return out;
	}

	private void walk(int start) {
		Deque<Integer> work = new ArrayDeque<>();
		work.push(start);
		while (!work.isEmpty()) {
			int at = work.pop();
			while ((at = resolve(at)) < code.length) {
				Integer seen = emitted.get(at);
				if (seen != null) {
					if (!tail(at)) mark(variables != null ? "continue at " + seen : "continue");
					break;
				}
				emitted.put(at, out.size());
				AbstractInsnNode insn = code[at];
				if (insn.getOpcode() == Opcodes.GOTO) {
					// Only a jump that leads back to itself is left after resolving.
					mark("loop");
					break;
				} else if (insn instanceof JumpInsnNode jump) {
					branch(jump, at, work);
					break;
				} else if (insn instanceof TableSwitchInsnNode table) {
					List<Integer> keys = new ArrayList<>();
					for (int key = table.min; key <= table.max; key++) keys.add(key);
					cases(table, keys, table.labels, table.dflt, work);
					break;
				} else if (insn instanceof LookupSwitchInsnNode lookup) {
					cases(lookup, lookup.keys, lookup.labels, lookup.dflt, work);
					break;
				} else {
					emit(insn);
					if (ends(insn.getOpcode())) break;
					at++;
				}
			}
		}
	}

	/** Where the code goes on from an instruction: a jump that is always taken is where it leads. */
	private int resolve(int at) {
		for (int hops = 0; hops < code.length && at < code.length && code[at].getOpcode() == Opcodes.GOTO; hops++) {
			at = labels.get(((JumpInsnNode) code[at]).label);
		}
		return at;
	}

	private static boolean ends(int opcode) {
		return opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN || opcode == Opcodes.ATHROW;
	}

	/** Repeats a short straight line to a return, which one compiler shares between paths and another copies. */
	private boolean tail(int start) {
		List<AbstractInsnNode> line = new ArrayList<>();
		for (int at = start; at < code.length && line.size() < SHORT_TAIL; at = resolve(at + 1)) {
			AbstractInsnNode insn = code[at];
			if (insn instanceof JumpInsnNode || insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode) return false;
			line.add(insn);
			if (ends(insn.getOpcode())) {
				line.forEach(this::emit);
				return true;
			}
		}
		return false;
	}

	private void branch(JumpInsnNode jump, int at, Deque<Integer> work) {
		int opcode = jump.getOpcode();
		int target = labels.get(jump.label);
		boolean inverted = switch (opcode) {
			case Opcodes.IFNE, Opcodes.IFGE, Opcodes.IFLE, Opcodes.IF_ICMPNE, Opcodes.IF_ICMPGE, Opcodes.IF_ICMPLE, Opcodes.IF_ACMPNE,
					Opcodes.IFNONNULL -> true;
			default -> false;
		};
		int canonical = !inverted ? opcode : switch (opcode) {
			case Opcodes.IFNE -> Opcodes.IFEQ;
			case Opcodes.IFGE -> Opcodes.IFLT;
			case Opcodes.IFLE -> Opcodes.IFGT;
			case Opcodes.IF_ICMPNE -> Opcodes.IF_ICMPEQ;
			case Opcodes.IF_ICMPGE -> Opcodes.IF_ICMPLT;
			case Opcodes.IF_ICMPLE -> Opcodes.IF_ICMPGT;
			case Opcodes.IF_ACMPNE -> Opcodes.IF_ACMPEQ;
			default -> Opcodes.IFNULL;
		};
		if (!hide(jump)) out.add("op" + canonical);
		// The stack is read last in, first out: the path where the condition holds comes first.
		work.push(inverted ? target : at + 1);
		work.push(inverted ? at + 1 : target);
	}

	/**
	 * A switch by what each case is for: a constant of an enum whatever number the compiler gave it, and no case that only
	 * goes where every other value goes.
	 */
	private void cases(AbstractInsnNode insn, List<Integer> keys, List<LabelNode> targets, LabelNode fallback, Deque<Integer> work) {
		Map<Integer, String> names = constants.get(insn);
		int otherwise = resolve(labels.get(fallback));
		List<Map.Entry<String, Integer>> cases = new ArrayList<>();
		for (int i = 0; i < keys.size(); i++) {
			int target = resolve(labels.get(targets.get(i)));
			if (target == otherwise) continue;
			String key = String.valueOf(keys.get(i));
			cases.add(Map.entry(names == null ? key : names.getOrDefault(keys.get(i), key), target));
		}
		if (names != null) cases.sort(Map.Entry.comparingByKey());
		if (!hide(insn)) out.add("switch " + cases.stream().map(Map.Entry::getKey).toList());
		work.push(otherwise);
		for (int i = cases.size() - 1; i >= 0; i--) work.push(cases.get(i).getValue());
	}

	/** Learns what the numbers of a switch mean, when it is over an enum through the table the compiler made for the file. */
	private void findConstants(int at) {
		if (at < 3 || code[at - 1].getOpcode() != Opcodes.IALOAD
				|| !(code[at - 2] instanceof MethodInsnNode ordinal && ordinal.name.equals("ordinal") && ordinal.desc.equals("()I"))) {
			return;
		}
		// Between the table and its index stands what is switched on; past a jump it can't be told whose table a read is.
		for (int i = at - 3; i >= 0 && !(code[i] instanceof JumpInsnNode || code[i] instanceof TableSwitchInsnNode
				|| code[i] instanceof LookupSwitchInsnNode); i--) {
			if (code[i] instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC && field.desc.equals("[I")) {
				ClassNode table = tables.apply(field.owner);
				if (table == null || !NestedClasses.isSwitchMap(table)) return;
				tableReads.add(field);
				constants.put(code[at], SwitchMaps.constants(table, field.name));
				return;
			}
		}
	}

	private String slot(AbstractInsnNode insn) {
		if (variables == null) return "";
		Object variable = variables.get(insn);
		return variable instanceof Integer parameter ? " p" + parameter : " v" + numbers.computeIfAbsent(variable, key -> numbers.size());
	}

	private static String name(String text) {
		return ANONYMOUS.matcher(text).replaceAll("\\$#");
	}

	private void emit(AbstractInsnNode insn) {
		if (hide(insn)) return;
		String op = "op" + insn.getOpcode();
		if (tableReads.contains(insn)) out.add("switch table");
		else if (insn instanceof VarInsnNode) out.add(op + slot(insn));
		else if (insn instanceof IincInsnNode iinc) out.add(op + slot(iinc) + " " + iinc.incr);
		else if (insn instanceof IntInsnNode value) out.add(op + " " + value.operand);
		else if (insn instanceof TypeInsnNode type) out.add(op + " " + name(type.desc));
		else if (insn instanceof FieldInsnNode field) out.add(op + " " + name(field.owner + "." + field.name + ":" + field.desc));
		else if (insn instanceof MethodInsnNode call) out.add(op + " " + name(call.owner + "." + call.name + call.desc));
		else if (insn instanceof LdcInsnNode ldc) out.add(op + " " + ldc.cst.getClass().getSimpleName() + " " + name(ldc.cst.toString()));
		else if (insn instanceof MultiANewArrayInsnNode array) out.add(op + " " + name(array.desc) + " " + array.dims);
		else if (insn instanceof InvokeDynamicInsnNode dynamic) dynamic(dynamic);
		else out.add(op);
	}

	private void dynamic(InvokeDynamicInsnNode insn) {
		List<MethodNode> bodies = new ArrayList<>();
		StringBuilder token = new StringBuilder("invokedynamic ").append(insn.name).append(insn.desc).append(' ').append(insn.bsm);
		for (Object argument : insn.bsmArgs) {
			MethodNode lambda = argument instanceof Handle handle ? lambda(owner, handle) : null;
			if (lambda != null) bodies.add(lambda);
			token.append(' ').append(lambda != null ? "lambda" + lambda.desc
					: argument instanceof Object[] array ? Arrays.toString(array) : argument.toString());
		}
		out.add(name(token.toString()));
		if (hidden != null) return;
		for (MethodNode body : bodies) {
			if (open.contains(body.name + body.desc)) continue;
			CanonicalCode lambda = new CanonicalCode(owner, body, variables != null, tables, open);
			out.addAll(lambda.read());
			out.add("end of lambda");
		}
	}

	/**
	 * The body of the lambda a handle refers to, or null when the handle is no lambda of this class. A lambda has the name
	 * the compiler gave it, or the one Intermediary gave the game's.
	 */
	public static MethodNode lambda(ClassNode owner, Handle handle) {
		String name = handle.getName();
		if (!handle.getOwner().equals(owner.name) || !name.startsWith("lambda$") && !name.startsWith("method_")) return null;
		for (MethodNode method : owner.methods) {
			if (method.name.equals(name) && method.desc.equals(handle.getDesc())
					&& (method.access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) == Opcodes.ACC_SYNTHETIC) {
				return method;
			}
		}
		return null;
	}
}
