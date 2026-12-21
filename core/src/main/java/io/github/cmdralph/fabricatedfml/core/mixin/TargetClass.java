package io.github.cmdralph.fabricatedfml.core.mixin;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/** A class of the game that a mixin goes into. */
final class TargetClass {
	private final String name;
	private final ClassIndex.ClassInfo info;
	private final ClassIndex world;
	private ClassNode node;
	private boolean read;

	TargetClass(String name, ClassIndex.ClassInfo info, ClassIndex world) {
		this.name = name;
		this.info = info;
		this.world = world;
	}

	String name() {
		return name;
	}

	/** Its members and hierarchy, with tweaks and known additions. */
	ClassIndex.ClassInfo info() {
		return info;
	}

	boolean isInterface() {
		return (info.access() & Opcodes.ACC_INTERFACE) != 0;
	}

	/**
	 * Whether a member {@link #info} has is not in the class file but added by a mixin, which says nothing of whether it is
	 * static.
	 *
	 * @param entry as {@code additions} writes it
	 */
	boolean isAddition(String entry) {
		ClassNode declared = node();
		if (declared == null) return true;
		return declared.methods.stream().noneMatch(method -> entry.equals(method.name + method.desc))
				&& declared.fields.stream().noneMatch(field -> entry.equals(field.name + ":" + field.desc));
	}

	/** The class with its code, or {@code null} where it can't be read. */
	ClassNode node() {
		if (!read) {
			read = true;
			node = world.readNode(name);
		}
		return node;
	}
}
