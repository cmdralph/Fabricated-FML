/*
 * Copyright (c) SpongePowered <https://www.spongepowered.org>
 * Copyright (c) contributors
 * Ported from Mixin's Locals, under the MIT License in NOTICE.
 */
package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Variable;

/**
 * What Mixin 0.17.5 takes to be in a method's local variables at each instruction: the newer of its two
 * {@code Locals.getLocalsAt}, which goes through the frames, loads and stores up to there and asks the variable table what a
 * slot holds. Its rules are kept as they are, the odd ones too. A mod below 0.10.0 gets the older walk,
 * {@link OldMixinLocals}; what arguments are called depends on the level as well.
 */
final class MixinLocals {
	/** An entry of a variable table. Its range is in halves of places, for labels that are put behind an instruction. */
	record Entry(Variable variable, int start, int end) {
	}

	/**
	 * A variable that a frame no longer has: still there at the instruction after it, and a later load or store may bring it
	 * back.
	 */
	private static final class Gone {
		private final Variable variable;
		private final boolean chopped;
		private final int since;
		private int frames;

		Gone(Variable variable, boolean chopped, int since) {
			this.variable = variable;
			this.chopped = chopped;
			this.since = since;
		}
	}

	private final String owner;
	private final MethodNode method;
	private final Budget budget;
	private final AbstractInsnNode[] code;
	private final List<AbstractInsnNode> real = new ArrayList<>();
	private final Map<AbstractInsnNode, Integer> places = new IdentityHashMap<>();
	private final Variable[] arguments;
	/** The names Mixin gives arguments where it takes none from the variable table. */
	private final Map<Variable, String> given = new IdentityHashMap<>();
	private final int level;
	/** The first slot after the arguments. */
	private final int locals;
	private final Variable[][] at;
	private final List<Entry> table = new ArrayList<>();
	private List<Entry> madeUp;

	/**
	 * @param method with its frames expanded, as Mixin reads a class it changes
	 * @param frames the same method's frames as they are written, which Mixin reads besides
	 * @param level  the {@link MixinLevel} by whose rules Mixin runs the mod's mixins
	 */
	MixinLocals(String owner, MethodNode method, List<FrameNode> frames, Budget budget, int level) {
		this.level = level;
		this.owner = owner;
		this.method = method;
		this.budget = budget;
		code = method.instructions.toArray();
		budget.spend((code.length + 1L) * (method.maxLocals + 1L));
		for (int i = 0; i < code.length; i++) {
			places.put(code[i], i);
			if (code[i].getOpcode() >= 0) real.add(code[i]);
		}
		if (method.localVariables != null) {
			for (LocalVariableNode entry : method.localVariables) {
				table.add(new Entry(new Variable(entry.index, entry.name, entry.desc), 2 * places.get(entry.start), 2 * places.get(entry.end)));
			}
		}
		arguments = new Variable[method.maxLocals];
		locals = initial();
		at = level < MixinLevel.V0_10_0 ? OldMixinLocals.run(this, code, frames, atStart(), locals) : run(atStart(), frames);
		// What an annotation that asks for the arguments only is shown, which below 0.17.0 numbers by slot.
		int number = -firstArgument();
		for (int slot = 0; slot < arguments.length; slot++) {
			if (arguments[slot] == null) continue;
			name(arguments[slot], number, level < MixinLevel.V0_17_0 ? slot : number);
			number++;
		}
	}

	/**
	 * Notes the name Mixin starts an argument with, where that isn't the one in the variable table. From 0.17.0 on it is the
	 * table's, else the one in the method's list of parameters, else {@code arg} and a number; before, always the latter.
	 *
	 * @param number   the argument's among the parameters, below zero for {@code this}
	 * @param numbered what follows {@code arg}
	 */
	private void name(Variable argument, int number, int numbered) {
		if (number < 0) {
			given.put(argument, "this");
			return;
		}
		if (level >= MixinLevel.V0_17_0) {
			if (argument.name() != null) return;
			String listed = method.parameters != null && number < method.parameters.size() ? method.parameters.get(number).name : null;
			if (listed != null) {
				given.put(argument, listed);
				return;
			}
		}
		given.put(argument, "arg" + numbered);
	}

	/** The arguments as a walk starts with them: a number for a name is the one among the parameters. */
	private Variable[] atStart() {
		Variable[] start = new Variable[arguments.length];
		int number = -firstArgument();
		for (int slot = 0; slot < start.length; slot++) {
			Variable argument = arguments[slot];
			if (argument == null) continue;
			start[slot] = new Variable(slot, argument.name(), argument.desc());
			name(start[slot], number, number);
			number++;
		}
		return start;
	}

	private int initial() {
		int slot = 0;
		if ((method.access & Opcodes.ACC_STATIC) == 0) argument(slot++, "L" + owner + ";");
		for (Type type : Type.getArgumentTypes(method.desc)) {
			argument(slot, type.getDescriptor());
			slot += type.getSize();
		}
		return slot;
	}

	private void argument(int slot, String desc) {
		if (slot >= arguments.length) return;
		String name = null;
		for (Entry entry : table) {
			// Mixin takes the name of a slot whatever type the entry there has.
			if (entry.variable.slot() == slot) name = entry.variable.name();
		}
		arguments[slot] = new Variable(slot, name, desc);
	}

	/**
	 * Whether one of the variables found somewhere is of an entry Mixin makes up, which have no names; nor do the arguments
	 * of a method whose table lacks them.
	 */
	static boolean hasMadeUp(Variable[] found) {
		return Arrays.stream(found).anyMatch(variable -> variable != null && variable.name() == null);
	}

	/** The arguments by slot, which is all there is for {@code argsOnly}. */
	Variable[] arguments() {
		return arguments;
	}

	/**
	 * The name Mixin knows a variable by: where no table says one, {@code var} and the slot. An argument that starts with a
	 * number for its name keeps it until a load, a store or a frame looks it up.
	 */
	String called(Variable variable) {
		String name = given.get(variable);
		if (name != null) return name;
		return variable.name() != null ? variable.name() : "var" + variable.slot();
	}

	/** The first slot after the arguments. */
	int firstLocal() {
		return locals;
	}

	/** The real instruction of the method at a place among them. */
	AbstractInsnNode instruction(int place) {
		return real.get(place);
	}

	/** The first slot that an annotation can mean by its index: the one after {@code this}. */
	int firstArgument() {
		return (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
	}

	/** The variables by slot that Mixin finds at an instruction, a label or a frame of the method. */
	Variable[] at(AbstractInsnNode node) {
		AbstractInsnNode asked = node;
		for (int i = 0; i < 3 && (asked instanceof LabelNode || asked instanceof LineNumberNode); i++) {
			AbstractInsnNode next = asked.getNext();
			// The old walk goes on to a frame.
			if (next == null || level >= MixinLevel.V0_10_0 && next instanceof FrameNode) break;
			asked = next;
		}
		return at[places.get(asked)];
	}

	private Variable[][] run(Variable[] start, List<FrameNode> frames) {
		Variable[][] found = new Variable[code.length][];
		Object[] slots = Arrays.copyOf(start, start.length, Object[].class);
		int frameSize = locals;
		int known = locals;
		int frame = 0;
		VarInsnNode store = null;
		for (int i = 0; i < code.length; i++) {
			AbstractInsnNode insn = code[i];
			if (insn instanceof FrameNode) {
				for (Object slot : slots) {
					if (slot instanceof Gone gone) gone.frames++;
				}
			}
			if (store != null) {
				Variable stored = variable(i, store.var);
				slots[store.var] = stored;
				known = Math.max(known, store.var + 1);
				if (stored != null && store.var < slots.length - 1 && size(stored) == 2) {
					slots[store.var + 1] = null;
					known = Math.max(known, store.var + 2);
					revive(slots, known);
				}
				store = null;
			}
			if (insn instanceof FrameNode node) {
				FrameNode written = frames.get(frame++);
				// The size that a full frame has, or that the frame adds or takes away.
				int size = Math.max(frameSize(written, 0), locals);
				frameSize = switch (written.type) {
					case Opcodes.F_FULL -> Math.max(locals, Math.min(frameSize(node, locals), size));
					case Opcodes.F_APPEND -> frameSize + size;
					case Opcodes.F_CHOP -> Math.max(locals, frameSize - size);
					default -> frameSize;
				};
				if (written.type == Opcodes.F_FULL) known = frameSize;
				if (written.type == Opcodes.F_CHOP) {
					for (int slot = frameSize; slot < slots.length; slot++) {
						if (slots[slot] instanceof Variable variable) slots[slot] = new Gone(variable, true, i);
					}
					known = frameSize;
				} else {
					read(slots, node, i, frameSize, known);
				}
			} else if (insn instanceof VarInsnNode var) {
				if (insn.getOpcode() < Opcodes.ISTORE) {
					Variable loaded = variable(i, var.var);
					slots[var.var] = loaded;
					known = Math.max(known, var.var + (loaded == null ? 1 : size(loaded)));
					revive(slots, known);
				} else {
					store = var;
				}
			}
			found[i] = snapshot(slots, i);
		}
		return found;
	}

	/** What a frame's list says, slot by slot, and what becomes of the slots past it. */
	private void read(Object[] slots, FrameNode node, int place, int frameSize, int known) {
		List<Object> listed = node.local == null ? List.of() : node.local;
		for (int slot = 0, entry = 0; slot < slots.length; slot++, entry++) {
			Object value = entry < listed.size() ? listed.get(entry) : null;
			if (value instanceof String) {
				slots[slot] = variable(place, slot);
			} else if (value instanceof Integer) {
				if (value.equals(Opcodes.TOP)) {
					if (slots[slot] instanceof Gone gone && !gone.chopped) slots[slot] = gone.variable;
				} else if (value.equals(Opcodes.UNINITIALIZED_THIS) || value.equals(Opcodes.NULL)) {
					slots[slot] = null;
				} else {
					slots[slot] = variable(place, slot);
					if ((value.equals(Opcodes.LONG) || value.equals(Opcodes.DOUBLE)) && slot + 1 < slots.length) slots[++slot] = null;
				}
			} else if (value == null && slot >= locals && slot >= frameSize && frameSize > 0) {
				if (slot < known) slots[slot] = variable(place, slot);
				else if (slots[slot] instanceof Variable variable) slots[slot] = new Gone(variable, false, place);
			}
		}
	}

	/** The slots that a frame's list takes, or {@code least} if that is more. */
	static int frameSize(FrameNode frame, int least) {
		if (frame.local == null) return least;
		int size = 0;
		for (Object value : frame.local) size += Opcodes.LONG.equals(value) || Opcodes.DOUBLE.equals(value) ? 2 : 1;
		return Math.max(least, size);
	}

	/** A variable that was cut off comes back while only one frame has gone by; one past a frame's end always does. */
	private static void revive(Object[] slots, int known) {
		for (int slot = 0; slot < known && slot < slots.length; slot++) {
			if (slots[slot] instanceof Gone gone && (!gone.chopped || gone.frames <= 1)) slots[slot] = gone.variable;
		}
	}

	static Variable[] snapshot(Object[] slots, int place) {
		Variable[] found = new Variable[slots.length];
		for (int i = 0; i < slots.length; i++) {
			if (slots[i] instanceof Variable variable) found[i] = variable;
			else if (slots[i] instanceof Gone gone && place - gone.since <= 1) found[i] = gone.variable;
			// What the made-up table has for a slot that holds nothing is no variable.
			if (found[i] != null && found[i].desc() == null) found[i] = null;
		}
		return found;
	}

	private static int size(Variable variable) {
		return "J".equals(variable.desc()) || "D".equals(variable.desc()) ? 2 : 1;
	}

	/** What the variable table has for a slot at a place, which Mixin looks up in the table it makes up as well. */
	Variable variable(int place, int slot) {
		if (table.isEmpty()) {
			Entry entry = covering(madeUp(), 2 * place, slot);
			return entry == null ? null : entry.variable;
		}
		int position = 2 * place;
		Entry inRange = null;
		Entry fallback = null;
		budget.spend(table.size());
		for (Entry entry : table) {
			if (entry.variable.slot() != slot) continue;
			if (entry.start <= position && position < entry.end) inRange = entry;
			else if (inRange == null) fallback = entry;
		}
		if (inRange == null) inRange = covering(madeUp(), position, slot);
		Entry found = inRange != null ? inRange : fallback;
		return found == null ? null : found.variable;
	}

	private Entry covering(List<Entry> entries, int position, int slot) {
		Entry found = null;
		budget.spend(entries.size());
		for (Entry entry : entries) {
			if (entry.variable.slot() == slot && entry.start <= position && position < entry.end) found = entry;
		}
		return found;
	}

	private List<Entry> madeUp() {
		if (madeUp == null) madeUp = MadeUpTable.of(owner, method, budget);
		return madeUp;
	}
}
