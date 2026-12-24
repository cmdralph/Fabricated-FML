package io.github.cmdralph.fabricatedfml.core.mixin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The initialisers of the fields that mixins below 0.17.1 bring, by the class they go into. Mixin merges those of all such mods
 * into its constructors before it looks for an injection point of any of them, so what these count there counts too.
 */
public final class Initialisers {
	/** The instructions of a constructor that only calls the one above it. */
	private static final int SUPER_ONLY = 3;

	private final Map<String, List<MethodNode>> methods = new HashMap<>();
	private boolean isPartial;

	/** @param method a mixin's {@code <init>} or {@code <clinit>}, which has them */
	void add(String target, MethodNode method) {
		int size = 0;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn.getOpcode() >= 0) size++;
		}
		if (size <= SUPER_ONLY) return;
		methods.computeIfAbsent(target, key -> new ArrayList<>()).add(method);
	}

	/** Says that there are some that weren't read. */
	void leaveOut() {
		isPartial = true;
	}

	/** The methods that have those merged into a method of a class; {@code null} where not all are known. */
	List<MethodNode> into(String target, MethodNode method) {
		if (isPartial) return null;
		return methods.getOrDefault(target, List.of()).stream().filter(brought -> brought.name.equals(method.name)).toList();
	}
}
