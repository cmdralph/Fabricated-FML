/*
 * Copyright (c) SpongePowered <https://www.spongepowered.org>
 * Copyright (c) contributors
 * Ported from Mixin's Locals, under the MIT License in NOTICE.
 */
package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.Arrays;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.VarInsnNode;

import io.github.cmdralph.fabricatedfml.core.mixin.MixinProbe.Variable;

/**
 * The older of Mixin 0.17.5's two walks through a method, {@code Locals.getLocalsAt092}, by which it runs the mods that
 * accept a Fabric Loader below 0.12.0. A load or a store takes what the table says for its slot, a frame for every slot it
 * lists, and nothing else is kept: what a frame drops is gone, the second slot of a {@code long} or a {@code double} is left
 * as it was, and only a full frame can make the size that bounds what is dropped smaller. Kept as it is, the odd ways too.
 */
final class OldMixinLocals {
	private OldMixinLocals() {
	}

	/**
	 * What is in the variables behind each instruction of the method.
	 *
	 * @param locals    looks a slot up in the variable table
	 * @param code      the method's instructions, its frames expanded
	 * @param frames    its frames as they are written, which give the sizes
	 * @param arguments what the variables hold where the method starts
	 * @param first     the first slot after the arguments
	 */
	static Variable[][] run(MixinLocals locals, AbstractInsnNode[] code, List<FrameNode> frames, Variable[] arguments, int first) {
		Variable[][] found = new Variable[code.length][];
		Object[] slots = Arrays.copyOf(arguments, arguments.length, Object[].class);
		int frameSize = first;
		int lastFrameSize = first;
		int frame = -1;
		VarInsnNode store = null;
		for (int i = 0; i < code.length; i++) {
			AbstractInsnNode insn = code[i];
			if (store != null) {
				slots[store.var] = locals.variable(i, store.var);
				store = null;
			}
			if (insn instanceof FrameNode node) {
				frame++;
				if (node.type != Opcodes.F_SAME && node.type != Opcodes.F_SAME1) {
					FrameNode written = frame < frames.size() ? frames.get(frame) : null;
					if (written != null && written.type == Opcodes.F_FULL) {
						// The number of entries, not of slots.
						frameSize = Math.min(frameSize, written.local == null ? 0 : written.local.size());
					} else {
						FrameNode told = written != null ? written : node;
						frameSize = resized(frameSize, told.type, MixinLocals.frameSize(told, 0));
					}
					if (node.type == Opcodes.F_CHOP) {
						for (int slot = frameSize; slot < slots.length; slot++) slots[slot] = null;
						lastFrameSize = frameSize;
					} else {
						int from = node.type == Opcodes.F_APPEND ? lastFrameSize : 0;
						lastFrameSize = frameSize;
						read(locals, slots, node, i, from, first, frameSize);
					}
				}
			} else if (insn instanceof VarInsnNode variable) {
				if (insn.getOpcode() >= Opcodes.ILOAD && insn.getOpcode() <= Opcodes.SALOAD) {
					slots[variable.var] = locals.variable(i, variable.var);
				} else {
					store = variable;
				}
			}
			found[i] = MixinLocals.snapshot(slots, i);
		}
		return found;
	}

	private static int resized(int size, int type, int listed) {
		return switch (type) {
			case Opcodes.F_NEW, Opcodes.F_FULL -> listed;
			case Opcodes.F_APPEND -> size + listed;
			case Opcodes.F_CHOP -> Math.max(0, size - listed);
			default -> size;
		};
	}

	/** What a frame's list says from a slot on; a {@code long} or a {@code double} takes one entry and two slots. */
	private static void read(MixinLocals locals, Object[] slots, FrameNode node, int place, int from, int first, int frameSize) {
		List<Object> listed = node.local == null ? List.of() : node.local;
		for (int slot = from, entry = 0; slot < slots.length; slot++, entry++) {
			Object value = entry < listed.size() ? listed.get(entry) : null;
			if (value instanceof String) {
				slots[slot] = locals.variable(place, slot);
			} else if (value instanceof Integer) {
				if (value.equals(Opcodes.UNINITIALIZED_THIS) || value.equals(Opcodes.NULL)) {
					slots[slot] = null;
				} else if (!value.equals(Opcodes.TOP)) {
					slots[slot] = locals.variable(place, slot);
					if ((value.equals(Opcodes.LONG) || value.equals(Opcodes.DOUBLE)) && slot + 1 < slots.length) slots[++slot] = null;
				}
			} else if (value == null && slot >= first && slot >= frameSize && frameSize > 0) {
				slots[slot] = null;
			}
		}
	}
}
