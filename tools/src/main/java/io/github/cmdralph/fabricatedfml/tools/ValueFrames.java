package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * A game that was made to run and not to be changed, as Minecraft 1.20.1 ships, has frames that leave out the locals that
 * are read no more. Code put into one of its methods reads the object and parameters all the same, so the frames on the way
 * to it get them back.
 */
final class ValueFrames {
	/** The slot behind a long's or a double's, which a frame doesn't list. */
	private static final Object SECOND = new Object();

	private ValueFrames() {
	}

	/**
	 * @param owner  the class, by internal name
	 * @param method with expanded frames
	 * @param read   the slots of the object and of the parameters that the code put in reads, none of which the method stores
	 *               to before that code
	 * @param last   the last instruction put in
	 */
	static void keep(String owner, MethodNode method, Set<Integer> read, AbstractInsnNode last) {
		// The object of a constructor is the class's only once the other constructor has run.
		int ready = method.name.equals("<init>") ? method.instructions.indexOf(References.constructorCall(method)) : -1;
		for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null && insn != last; insn = insn.getNext()) {
			if (!(insn instanceof FrameNode frame)) continue;
			List<Object> slots = new ArrayList<>();
			for (Object local : frame.local == null ? List.of() : frame.local) {
				slots.add(local);
				if (local == Opcodes.LONG || local == Opcodes.DOUBLE) slots.add(SECOND);
			}
			for (int slot : read) {
				Object type = type(owner, method, slot);
				if (slot == 0 && method.instructions.indexOf(frame) < ready) continue;
				while (slots.size() <= slot) slots.add(Opcodes.TOP);
				if (slots.get(slot) != Opcodes.TOP) continue;
				slots.set(slot, type);
				if (type == Opcodes.LONG || type == Opcodes.DOUBLE) {
					if (slots.size() == slot + 1) slots.add(SECOND);
					else slots.set(slot + 1, SECOND);
				}
			}
			frame.local = new ArrayList<>(slots.stream().filter(one -> one != SECOND).toList());
		}
	}

	/** How a frame writes what the method is given in a slot. */
	private static Object type(String owner, MethodNode method, int slot) {
		int at = 0;
		if ((method.access & Opcodes.ACC_STATIC) == 0) {
			if (slot == 0) return owner;
			at = 1;
		}
		for (Type parameter : Type.getArgumentTypes(method.desc)) {
			if (at == slot) {
				return switch (parameter.getSort()) {
					case Type.LONG -> Opcodes.LONG;
					case Type.DOUBLE -> Opcodes.DOUBLE;
					case Type.FLOAT -> Opcodes.FLOAT;
					case Type.OBJECT, Type.ARRAY -> parameter.getInternalName();
					default -> Opcodes.INTEGER;
				};
			}
			at += parameter.getSize();
		}
		throw new IllegalStateException(owner + "." + method.name + method.desc + " is given nothing in slot " + slot);
	}
}
