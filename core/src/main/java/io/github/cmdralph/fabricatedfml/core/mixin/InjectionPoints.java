package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * The instructions of one method that an {@code @At} or a {@code @Constant} picks. A result of {@code null} means that
 * can't be told from here: a point of another kind (an {@code @Expression}, a custom one), a local variable picked by a
 * discriminator, or a slice that ends at one of those. Or Mixin stops over it, which {@link #refusal} says.
 */
final class InjectionPoints {
	private final InsnList all;
	private final List<AbstractInsnNode> code = new ArrayList<>();
	private final UnaryOperator<String> resolve;
	private final Budget budget;
	private final int level;
	private String refusal;

	/**
	 * @param method  with its labels, which count where a point is shifted
	 * @param resolve the mixin's refmap
	 * @param level   the {@link MixinLevel} by whose rules Mixin runs the mixin
	 */
	InjectionPoints(MethodNode method, UnaryOperator<String> resolve, Budget budget, int level) {
		all = method.instructions;
		this.level = level;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn.getOpcode() >= 0) code.add(insn);
		}
		this.resolve = resolve;
		this.budget = budget;
		budget.spend(method.instructions.size());
	}

	/** Why Mixin stops over a point or a slice that was asked for, or {@code null}. */
	String refusal() {
		return refusal;
	}

	/** The instructions an {@code @At} picks in the slice it names. */
	List<AbstractInsnNode> at(AnnotationNode at, List<AnnotationNode> slices) {
		return within(at, range(Annotations.string(at, "slice", ""), slices));
	}

	/** The same for an injector without slice ids, where the declared slice bounds every point. */
	List<AbstractInsnNode> atInOnlySlice(AnnotationNode at, List<AnnotationNode> slices) {
		return within(at, slices.isEmpty() ? whole() : bounds(slices.get(0)));
	}

	/**
	 * Whether what an {@code @At} picks in this constructor may lie further along: an initialiser that Mixin merges into it
	 * first counts as well, or ends the slice.
	 *
	 * @param brought the methods with those initialisers, or {@code null} where they aren't all known
	 */
	boolean countsInitialisers(AnnotationNode at, List<AnnotationNode> slices, List<MethodNode> brought) {
		return isAmong(slices, brought) || isCounted(at) && isAmong(at, brought);
	}

	/** The same for a {@code @Constant}. */
	boolean countsInitialisersFor(AnnotationNode constant, List<AnnotationNode> slices, List<MethodNode> brought) {
		if (isAmong(slices, brought)) return true;
		if (Annotations.number(constant, "ordinal", -1) < 0) return false;
		ConstantMatch wanted = ConstantMatch.of(constant);
		return wanted == null || brought == null || brought.stream().anyMatch(method -> {
			InjectionPoints there = new InjectionPoints(method, resolve, budget, level);
			return !there.select(0, there.code.size() - 1, wanted::matches).isEmpty();
		});
	}

	private boolean isAmong(List<AnnotationNode> slices, List<MethodNode> brought) {
		for (AnnotationNode slice : slices) {
			for (String end : new String[] {"from", "to"}) {
				if (Annotations.value(slice, end) instanceof AnnotationNode at && isAmong(at, brought)) return true;
			}
		}
		return false;
	}

	/** Whether what is added in front of an instruction may have an {@code @At} take another. */
	private boolean isCounted(AnnotationNode at) {
		return Annotations.number(at, "ordinal", -1) >= 0 || Annotations.constant(at, "shift", "NONE").equals("BY")
				|| !specifier(at, "ALL").equals("ALL");
	}

	private boolean isAmong(AnnotationNode at, List<MethodNode> brought) {
		String kind = kind(at);
		// An initialiser has no return in it.
		if (kind.equals("HEAD") || kind.equals("CTOR_HEAD") || kind.equals("RETURN") || kind.equals("TAIL")) return false;
		if (brought == null) return true;
		boolean isShifted = Annotations.constant(at, "shift", "NONE").equals("BY");
		return brought.stream().anyMatch(method -> isShifted || new InjectionPoints(method, resolve, budget, level).mayHave(at));
	}

	/** Whether an {@code @At} may match something in this mixin's method, which loads the target itself all the time. */
	private boolean mayHave(AnnotationNode at) {
		String kind = kind(at);
		if (kind.equals("LOAD") || kind.equals("STORE")) return code.stream().anyMatch(insn -> insn instanceof VarInsnNode used && used.var != 0);
		List<AbstractInsnNode> found = matches(at, 0, code.size() - 1);
		return found == null || !found.isEmpty();
	}

	private List<AbstractInsnNode> within(AnnotationNode at, int[] range) {
		if (range == null) return null;
		List<AbstractInsnNode> found = match(at, range[0], range[1]);
		if (found == null || found.size() < 2) return found;
		return switch (specifier(at, "ALL")) {
			case "FIRST" -> found.subList(0, 1);
			case "LAST" -> last(found);
			case "ONE" -> refuse("an injection point has to match one instruction but matches " + found.size());
			default -> found;
		};
	}

	private List<AbstractInsnNode> refuse(String why) {
		refusal = why;
		return null;
	}

	/** The instructions a {@code @Constant} picks. */
	List<AbstractInsnNode> constant(AnnotationNode constant, List<AnnotationNode> slices) {
		int[] range = range(Annotations.string(constant, "slice", ""), slices);
		ConstantMatch wanted = ConstantMatch.of(constant);
		if (range == null || wanted == null) return null;
		return ordinal(select(range[0], range[1], wanted::matches), constant);
	}

	/** Whether the instruction comes before a constructor has called {@code this()} or {@code super()}. */
	boolean beforeDelegate(AbstractInsnNode insn) {
		int depth = 0;
		for (AbstractInsnNode current : code) {
			budget.spend(1);
			// Reached before the call of this() or super(), or it is that call.
			if (current == insn) return true;
			if (current.getOpcode() == Opcodes.NEW) {
				depth++;
			} else if (isConstructorCall(current) && depth-- == 0) {
				return false;
			}
		}
		return false;
	}

	/** The constructor call that belongs to a {@code NEW}, or {@code null}. */
	static MethodInsnNode constructorOf(AbstractInsnNode allocation) {
		int depth = 0;
		for (AbstractInsnNode insn = allocation.getNext(); insn != null; insn = insn.getNext()) {
			if (insn.getOpcode() == Opcodes.NEW) {
				depth++;
			} else if (isConstructorCall(insn) && depth-- == 0) {
				return (MethodInsnNode) insn;
			}
		}
		return null;
	}

	private static boolean isConstructorCall(AbstractInsnNode insn) {
		return insn.getOpcode() == Opcodes.INVOKESPECIAL && insn instanceof MethodInsnNode call && call.name.equals("<init>");
	}

	/** First and last instruction of the slice of that id, or of the method, the last before the first where it has none; {@code null} where unknown. */
	private int[] range(String id, List<AnnotationNode> slices) {
		for (AnnotationNode slice : slices) {
			if (Annotations.string(slice, "id", "").equals(id)) return bounds(slice);
		}
		return whole();
	}

	private int[] bounds(AnnotationNode slice) {
		// Where Mixin doesn't find an end, the slice starts with the method, or ends right where it starts.
		Integer from = end(Annotations.value(slice, "from"), 0, 0);
		Integer to = from == null ? null : end(Annotations.value(slice, "to"), all.size() - 1, from);
		if (to == null) return null;
		if (from > to) {
			refuse("a slice ends before it starts");
			return null;
		}
		int first = 0;
		while (first < code.size() && all.indexOf(code.get(first)) < from) first++;
		int last = code.size() - 1;
		while (last >= first && all.indexOf(code.get(last)) > to) last--;
		return new int[] {first, last};
	}

	private int[] whole() {
		return new int[] {0, code.size() - 1};
	}

	/**
	 * The place among all the method's nodes of a slice's end; {@code null} where unknown.
	 *
	 * @param absent  where it is if the slice names none
	 * @param missing and if there is no such instruction
	 */
	private Integer end(Object point, int absent, int missing) {
		if (!(point instanceof AnnotationNode at)) return absent;
		List<AbstractInsnNode> found = match(at, 0, code.size() - 1);
		if (found == null) return null;
		String specifier = specifier(at, "FIRST");
		if (specifier.equals("ALL") || specifier.equals("ONE") && found.size() != 1) {
			refuse(specifier.equals("ALL") ? "a slice can't end at all of several instructions"
					: "the end of a slice has to match one instruction but matches " + found.size());
			return null;
		}
		if (found.isEmpty()) return missing;
		int place = all.indexOf(found.get(specifier.equals("LAST") ? found.size() - 1 : 0));
		switch (Annotations.constant(at, "shift", "NONE")) {
			case "NONE" -> {
				// It lies behind the call and what stores its result.
				if (kind(at).equals("INVOKE_ASSIGN")) return null;
			}
			case "BEFORE" -> place--;
			case "AFTER" -> place++;
			// Mixin counts nodes that aren't kept here.
			default -> {
				return null;
			}
		}
		return place < 0 || place >= all.size() ? missing : place;
	}

	/** Which of several an {@code @At} takes, as it is written behind its kind. */
	private String specifier(AnnotationNode at, String fallback) {
		String value = Annotations.string(at, "value", "");
		String written = value.substring(kind(at).length());
		if (written.isEmpty() || level < MixinLevel.V0_16_5 && !Annotations.constant(at, "shift", "NONE").equals("NONE")) return fallback;
		return written.substring(1);
	}

	private static String kind(AnnotationNode at) {
		String value = Annotations.string(at, "value", "");
		for (String suffix : new String[] {":FIRST", ":LAST", ":ONE", ":ALL"}) {
			if (value.endsWith(suffix)) return value.substring(0, value.length() - suffix.length());
		}
		return value;
	}

	private List<AbstractInsnNode> match(AnnotationNode at, int from, int to) {
		List<AbstractInsnNode> found = matches(at, from, to);
		String kind = kind(at);
		return found == null || kind.equals("HEAD") || kind.equals("TAIL") ? found : ordinal(found, at);
	}

	/** All that an {@code @At} matches, whichever of them it takes. */
	private List<AbstractInsnNode> matches(AnnotationNode at, int from, int to) {
		if (code.isEmpty()) return null;
		return switch (kind(at)) {
			// A slice may have no instruction, only a label.
			case "HEAD" -> from > to ? null : List.of(code.get(from));
			case "RETURN" -> select(from, to, InjectionPoints::isReturn);
			case "TAIL" -> last(select(from, to, InjectionPoints::isReturn));
			case "INVOKE", "INVOKE_ASSIGN" -> invokes(at, from, to);
			case "INVOKE_STRING" -> invokesWithString(at, from, to);
			case "FIELD" -> fields(at, from, to);
			case "NEW" -> allocations(at, from, to);
			case "CONSTANT" -> {
				ConstantMatch wanted = ConstantMatch.of(Annotations.strings(at, "args"));
				yield wanted == null ? null : select(from, to, wanted::matches);
			}
			case "JUMP" -> {
				int opcode = Annotations.number(at, "opcode", -1);
				yield select(from, to, insn -> insn instanceof JumpInsnNode && (opcode < 0 || insn.getOpcode() == opcode));
			}
			// Which variable is meant is decided by the frames at run time; only a method without any is certain.
			case "LOAD" -> variables(from, to, Opcodes.ILOAD, Opcodes.ALOAD);
			case "STORE" -> variables(from, to, Opcodes.ISTORE, Opcodes.ASTORE);
			default -> null;
		};
	}

	private List<AbstractInsnNode> variables(int from, int to, int first, int last) {
		// The old rules look through the whole method.
		boolean isBounded = level >= MixinLevel.V0_10_0;
		return select(isBounded ? from : 0, isBounded ? to : code.size() - 1, insn -> isOpcodeIn(insn, first, last)).isEmpty() ? List.of() : null;
	}

	private static List<AbstractInsnNode> ordinal(List<AbstractInsnNode> found, AnnotationNode at) {
		int ordinal = Annotations.number(at, "ordinal", -1);
		if (ordinal < 0) return found;
		return ordinal < found.size() ? List.of(found.get(ordinal)) : List.of();
	}

	private static List<AbstractInsnNode> last(List<AbstractInsnNode> found) {
		return found.isEmpty() ? found : found.subList(found.size() - 1, found.size());
	}

	private static boolean isReturn(AbstractInsnNode insn) {
		return isOpcodeIn(insn, Opcodes.IRETURN, Opcodes.RETURN);
	}

	private static boolean isOpcodeIn(AbstractInsnNode insn, int first, int last) {
		return insn.getOpcode() >= first && insn.getOpcode() <= last;
	}

	private List<AbstractInsnNode> select(int from, int to, Predicate<AbstractInsnNode> wanted) {
		budget.spend(to - from + 1L);
		List<AbstractInsnNode> found = new ArrayList<>();
		for (int i = from; i <= to; i++) {
			if (wanted.test(code.get(i))) found.add(code.get(i));
		}
		return found;
	}

	private Selector target(AnnotationNode at) {
		String target = Annotations.string(at, "target", "");
		return target.isEmpty() ? null : Selector.parse(resolve.apply(target), true, budget);
	}

	private List<AbstractInsnNode> invokes(AnnotationNode at, int from, int to) {
		Selector selector = target(at);
		if (selector == null) return null;
		return limit(select(from, to, insn -> insn instanceof MethodInsnNode call
				&& selector.matches(call.owner, call.name, call.desc, budget)), selector);
	}

	/** {@code INVOKE_STRING}: calls that directly follow the loading of one string. */
	private List<AbstractInsnNode> invokesWithString(AnnotationNode at, int from, int to) {
		List<AbstractInsnNode> calls = invokes(at, from, to);
		String wanted = ConstantMatch.argument(Annotations.strings(at, "args"), "ldc");
		if (calls == null || wanted == null) return null;
		List<AbstractInsnNode> found = new ArrayList<>();
		for (AbstractInsnNode call : calls) {
			AbstractInsnNode before = call.getPrevious();
			while (before != null && before.getOpcode() < 0) before = before.getPrevious();
			if (before instanceof LdcInsnNode ldc && wanted.equals(ldc.cst)) found.add(call);
		}
		return found;
	}

	private List<AbstractInsnNode> fields(AnnotationNode at, int from, int to) {
		Selector selector = target(at);
		if (selector == null) return null;
		int opcode = Annotations.number(at, "opcode", -1);
		List<AbstractInsnNode> found = limit(select(from, to, insn -> insn instanceof FieldInsnNode field
				&& (opcode < 0 || field.getOpcode() == opcode)
				&& selector.matches(field.owner, field.name, field.desc, budget)), selector);
		// array= moves the point to the array access that follows.
		return ConstantMatch.argument(Annotations.strings(at, "args"), "array") != null && !found.isEmpty() ? null : found;
	}

	private static List<AbstractInsnNode> limit(List<AbstractInsnNode> found, Selector selector) {
		return found.size() > selector.max() ? found.subList(0, selector.max()) : found;
	}

	/** {@code NEW}: named by class, or by a constructor as {@code (args)La/B;}. */
	private List<AbstractInsnNode> allocations(AnnotationNode at, int from, int to) {
		String written = Annotations.string(at, "target", "");
		if (written.isEmpty()) written = ConstantMatch.argument(Annotations.strings(at, "args"), "class");
		if (written == null) return null;
		String target = resolve.apply(written).replaceAll("\\s", "");
		String type;
		String constructor = null;
		int close = target.indexOf(')');
		if (target.startsWith("(") && close > 0) {
			type = MixinClass.className(target.substring(close + 1));
			constructor = target.substring(0, close + 1) + "V";
		} else if (target.indexOf('(') >= 0) {
			return null;
		} else {
			type = MixinClass.className(target);
		}
		String wanted = constructor;
		return select(from, to, insn -> insn.getOpcode() == Opcodes.NEW && ((TypeInsnNode) insn).desc.equals(type)
				&& (wanted == null || constructs(insn, wanted)));
	}

	private static boolean constructs(AbstractInsnNode allocation, String desc) {
		MethodInsnNode call = constructorOf(allocation);
		return call != null && call.desc.equals(desc);
	}

	/** The type a value-producing constant pushes, or {@code null} where it isn't certain. */
	static Type constantType(AbstractInsnNode insn) {
		if (!(insn instanceof LdcInsnNode ldc)) return null;
		if (ldc.cst instanceof Float) return Type.FLOAT_TYPE;
		if (ldc.cst instanceof Long) return Type.LONG_TYPE;
		if (ldc.cst instanceof Double) return Type.DOUBLE_TYPE;
		if (ldc.cst instanceof String) return Type.getObjectType("java/lang/String");
		if (ldc.cst instanceof Type) return Type.getObjectType("java/lang/Class");
		return null;
	}
}
