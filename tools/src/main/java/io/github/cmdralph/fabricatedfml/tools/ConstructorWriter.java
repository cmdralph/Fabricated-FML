package io.github.cmdralph.fabricatedfml.tools;

import java.util.LinkedHashMap;
import java.util.Map;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Writes the class that carries a target's taken constructors. It is no mixin and is never loaded: the runtime copies its
 * methods into the target as they are, so they refer to the target throughout. Their lambdas get names of their own,
 * which can't meet the target's.
 */
final class ConstructorWriter {
	static final String PACKAGE = "io/github/cmdralph/fabricatedfml/neoforge/constructors/";
	private static final String LAMBDA = "ffml$new$";

	private ConstructorWriter() {
	}

	static String name(String target) {
		return PACKAGE + target.replace('/', '_').replace('$', '_');
	}

	static byte[] write(ClassMembers members) {
		ClassNode node = new ClassNode();
		node.visit(members.patched.version, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name(members.vanilla.name), null, members.vanilla.superName,
				null);
		Map<MethodNode, String> lambdas = new LinkedHashMap<>();
		members.constructors.values().forEach(used -> used.forEach(lambda -> lambdas.putIfAbsent(lambda, LAMBDA + lambdas.size())));
		for (MethodNode constructor : members.constructors.keySet()) {
			node.methods.add(renamed(members, constructor, constructor.name, constructor.access, lambdas));
		}
		lambdas.forEach((lambda, name) -> node.methods.add(renamed(members, lambda, name,
				Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC | lambda.access & Opcodes.ACC_STATIC, lambdas)));
		return MixinWriter.write(node, Map.of());
	}

	/** A copy of the method under a name and access, with its references to the lambdas following theirs. */
	private static MethodNode renamed(ClassMembers members, MethodNode method, String name, int access, Map<MethodNode, String> lambdas) {
		MethodNode copy = new MethodNode(access, name, method.desc, method.signature, method.exceptions.toArray(String[]::new));
		method.accept(copy);
		Map<String, String> names = new LinkedHashMap<>();
		lambdas.forEach((lambda, renamed) -> names.put(lambda.name + lambda.desc, renamed));
		String target = members.vanilla.name;
		for (AbstractInsnNode insn : copy.instructions) {
			if (insn instanceof MethodInsnNode call && call.owner.equals(target)) {
				call.name = names.getOrDefault(call.name + call.desc, call.name);
			} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
				Object[] arguments = dynamic.bsmArgs.clone();
				for (int i = 0; i < arguments.length; i++) {
					if (arguments[i] instanceof Handle handle && handle.getOwner().equals(target)
							&& names.containsKey(handle.getName() + handle.getDesc())) {
						arguments[i] = new Handle(handle.getTag(), target, names.get(handle.getName() + handle.getDesc()), handle.getDesc(),
								handle.isInterface());
					}
				}
				dynamic.bsmArgs = arguments;
			}
		}
		return copy;
	}
}
