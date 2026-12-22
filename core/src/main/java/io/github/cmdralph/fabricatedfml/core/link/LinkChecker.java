package io.github.cmdralph.fabricatedfml.core.link;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/**
 * Says which references of a class would fail at run time, from its bytes alone. Classes that only annotations, generic
 * signatures, {@code throws} clauses or the descriptors of members name are never resolved, so they are not reported.
 * All classes are taken to share one class loader and no named module. Thread-safe.
 */
public final class LinkChecker {
	private final MemberResolver resolver;

	/** @param world the game with its class tweaks and mixin additions, the libraries, the platform and every mod */
	public LinkChecker(ClassIndex world) {
		this.resolver = new MemberResolver(world);
	}

	/**
	 * The problems of one class, in the order of its declaration and code, each once.
	 *
	 * @throws IllegalArgumentException if the world does not hold the class, as when its file is too broken to index, or
	 *                                  a reference in its code lacks a name
	 */
	public List<LinkProblem> check(ClassNode node) {
		if ((node.access & Opcodes.ACC_MODULE) != 0) return List.of();
		Hierarchy self = resolver.checked(node.name);
		Set<LinkProblem> found = new LinkedHashSet<>();
		ClassChecks.supertypes(resolver, self, found);
		ClassChecks.finalOverrides(self, found);
		if ((self.self().access() & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) == 0) {
			ClassChecks.unimplemented(resolver, node.name, self, found);
		}
		try {
			checkCode(node, self, found);
		} catch (NullPointerException e) {
			// ASM hands on a null where a broken constant pool names nothing.
			throw new IllegalArgumentException("Broken class file: " + node.name, e);
		}
		return List.copyOf(found);
	}

	private void checkCode(ClassNode node, Hierarchy self, Set<LinkProblem> found) {
		for (MethodNode method : node.methods) {
			CodeChecks code = new CodeChecks(resolver, self, node.version, method.name, method.desc, found);
			for (AbstractInsnNode instruction : method.instructions) {
				Fence.check();
				code.instruction(instruction);
				if (instruction instanceof InvokeDynamicInsnNode dynamic) code.lambda(dynamic);
			}
			for (TryCatchBlockNode block : method.tryCatchBlocks) {
				if (block.type != null) code.classRef(block.type);
			}
		}
	}
}
