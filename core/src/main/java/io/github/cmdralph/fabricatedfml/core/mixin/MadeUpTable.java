package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.mixin.MixinLocals.Entry;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Variable;

/**
 * The variable table Mixin makes up where a method's own says nothing of a slot: an entry for each stretch of code over which
 * the slot holds one type, and one without a type where it holds nothing yet. Mixin calls them {@code var} and the slot; they
 * have no name here, so that one is not taken to be another than the variable the table had a name for. Mixin asks a
 * verifier for the types; here they are told by what is stored or caught, which is the same but for two classes whose
 * superclass it would find.
 */
final class MadeUpTable {
	private static final String ANY = "Ljava/lang/Object;";
	private static final String THROWABLE = "Ljava/lang/Throwable;";
	/** A slot of a reached instruction that holds nothing. */
	private static final String NOTHING = "";

	private final AbstractInsnNode[] code;
	private final Map<AbstractInsnNode, Integer> places = new IdentityHashMap<>();
	private final String[][] before;
	/** What each store that takes what was caught gets, by its place. */
	private final Map<Integer, String> caught = new HashMap<>();
	private final Deque<Integer> pending = new ArrayDeque<>();
	private final Budget budget;

	private MadeUpTable(MethodNode method, Budget budget) {
		this.budget = budget;
		code = method.instructions.toArray();
		for (int i = 0; i < code.length; i++) places.put(code[i], i);
		before = new String[code.length][];
	}

	static List<Entry> of(String owner, MethodNode method, Budget budget) {
		if (method.instructions.size() == 0) return List.of();
		MadeUpTable table = new MadeUpTable(method, budget);
		table.run(owner, method);
		return table.entries(method.maxLocals);
	}

	private void run(String owner, MethodNode method) {
		String[] start = new String[method.maxLocals];
		Arrays.fill(start, NOTHING);
		int slot = 0;
		if ((method.access & Opcodes.ACC_STATIC) == 0 && slot < start.length) start[slot++] = "L" + owner + ";";
		for (Type type : Type.getArgumentTypes(method.desc)) {
			if (slot < start.length) start[slot] = plain(type);
			slot += type.getSize();
		}
		for (TryCatchBlockNode block : method.tryCatchBlocks) {
			int first = places.get(block.handler);
			while (first < code.length && code[first].getOpcode() < 0) first++;
			String type = block.type == null ? THROWABLE : Type.getObjectType(block.type).getDescriptor();
			// Two of them make what both are, which only their superclasses tell.
			caught.merge(first, type, (one, other) -> one.equals(other) ? one : THROWABLE);
		}
		reach(0, start);
		while (!pending.isEmpty()) {
			int at = pending.pop();
			budget.spend(1L + before[at].length);
			String[] after = after(at);
			for (TryCatchBlockNode block : method.tryCatchBlocks) {
				if (at < places.get(block.start) || at >= places.get(block.end)) continue;
				reach(places.get(block.handler), before[at]);
				reach(places.get(block.handler), after);
			}
			successors(at, after);
		}
	}

	private void successors(int at, String[] after) {
		AbstractInsnNode insn = code[at];
		int opcode = insn.getOpcode();
		List<LabelNode> jumps = new ArrayList<>();
		if (insn instanceof JumpInsnNode jump) {
			jumps.add(jump.label);
		} else if (insn instanceof TableSwitchInsnNode table) {
			jumps.add(table.dflt);
			jumps.addAll(table.labels);
		} else if (insn instanceof LookupSwitchInsnNode lookup) {
			jumps.add(lookup.dflt);
			jumps.addAll(lookup.labels);
		}
		jumps.forEach(label -> reach(places.get(label), after));
		boolean ends = opcode == Opcodes.GOTO || opcode == Opcodes.ATHROW || opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN
				|| insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode;
		if (!ends && at + 1 < code.length) reach(at + 1, after);
	}

	private void reach(int at, String[] state) {
		budget.spend(1L + state.length);
		if (before[at] == null) {
			before[at] = state.clone();
			pending.push(at);
			return;
		}
		boolean changed = false;
		for (int i = 0; i < state.length; i++) {
			String merged = merge(before[at][i], state[i]);
			if (!merged.equals(before[at][i])) {
				before[at][i] = merged;
				changed = true;
			}
		}
		if (changed) pending.push(at);
	}

	private static String merge(String one, String other) {
		if (one.equals(other)) return one;
		boolean references = one.length() > 1 && other.length() > 1;
		return references ? ANY : NOTHING;
	}

	private String[] after(int at) {
		if (!(code[at] instanceof VarInsnNode store) || store.getOpcode() < Opcodes.ISTORE || store.getOpcode() > Opcodes.ASTORE
				|| store.var >= before[at].length) {
			return before[at];
		}
		String[] after = before[at].clone();
		int slot = store.var;
		after[slot] = switch (store.getOpcode()) {
			case Opcodes.ISTORE -> "I";
			case Opcodes.LSTORE -> "J";
			case Opcodes.FSTORE -> "F";
			case Opcodes.DSTORE -> "D";
			default -> stored(at);
		};
		boolean isWide = store.getOpcode() == Opcodes.LSTORE || store.getOpcode() == Opcodes.DSTORE;
		if (isWide && slot + 1 < after.length) after[slot + 1] = NOTHING;
		if (slot > 0 && (after[slot - 1].equals("J") || after[slot - 1].equals("D"))) after[slot - 1] = NOTHING;
		return after;
	}

	/** The type of the object an instruction stores, as the instruction before it leaves it. */
	private String stored(int at) {
		String thrown = caught.get(at);
		if (thrown != null) return thrown;
		AbstractInsnNode insn = code[at].getPrevious();
		while (insn != null && (insn.getOpcode() < 0 || insn.getOpcode() == Opcodes.DUP)) insn = insn.getPrevious();
		if (insn instanceof MethodInsnNode call) {
			return call.name.equals("<init>") ? Type.getObjectType(call.owner).getDescriptor() : reference(Type.getReturnType(call.desc));
		}
		if (insn instanceof InvokeDynamicInsnNode dynamic) return reference(Type.getReturnType(dynamic.desc));
		if (insn instanceof FieldInsnNode field) return reference(Type.getType(field.desc));
		if (insn instanceof TypeInsnNode type && type.getOpcode() != Opcodes.INSTANCEOF) {
			String desc = Type.getObjectType(type.desc).getDescriptor();
			return type.getOpcode() == Opcodes.ANEWARRAY ? "[" + desc : desc;
		}
		if (insn instanceof LdcInsnNode constant && constant.cst instanceof String) return "Ljava/lang/String;";
		if (insn instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD && load.var < before[at].length
				&& before[at][load.var].length() > 1) {
			return before[at][load.var];
		}
		return ANY;
	}

	private static String reference(Type type) {
		return type.getSort() == Type.OBJECT || type.getSort() == Type.ARRAY ? type.getDescriptor() : ANY;
	}

	/** A verifier takes the small numbers for ints. */
	private static String plain(Type type) {
		return type.getSort() >= Type.BOOLEAN && type.getSort() <= Type.INT ? "I" : type.getDescriptor();
	}

	private List<Entry> entries(int slots) {
		List<Entry> entries = new ArrayList<>();
		String[] held = new String[slots];
		String[] known = new String[slots];
		String[] desc = new String[slots];
		int[] since = new int[slots];
		for (int i = 0; i < code.length; i++) {
			if (before[i] == null) continue;
			budget.spend(1L + slots);
			// A range starts and ends at a label, or at one put behind the instruction.
			int position = code[i] instanceof LabelNode ? 2 * i : 2 * i + 1;
			for (int slot = 0; slot < slots; slot++) {
				if (Objects.equals(before[i][slot], held[slot])) continue;
				if (held[slot] != null) {
					entries.add(new Entry(new Variable(slot, null, desc[slot]), since[slot], position));
				}
				held[slot] = before[i][slot];
				desc[slot] = held[slot].equals(NOTHING) ? known[slot] : held[slot];
				since[slot] = position;
				if (desc[slot] != null) known[slot] = desc[slot];
			}
		}
		for (int slot = 0; slot < slots; slot++) {
			if (held[slot] != null) {
				entries.add(new Entry(new Variable(slot, null, desc[slot]), since[slot], 2 * code.length));
			}
		}
		return entries;
	}
}
