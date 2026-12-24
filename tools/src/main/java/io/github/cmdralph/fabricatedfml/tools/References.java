package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.List;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;

/** What a method's instructions refer to. */
public final class References {
	/** A use of a class, or of one of its members when {@code name} isn't null. */
	public record Reference(String owner, String name, String desc) {
	}

	private References() {
	}

	public static List<Reference> of(MethodNode method) {
		List<Reference> references = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) references.add(new Reference(call.owner, call.name, call.desc));
			else if (insn instanceof FieldInsnNode field) references.add(new Reference(field.owner, field.name, field.desc));
			else if (insn instanceof TypeInsnNode type) type(Type.getObjectType(type.desc), references);
			else if (insn instanceof MultiANewArrayInsnNode array) type(Type.getType(array.desc), references);
			else if (insn instanceof LdcInsnNode ldc) constant(ldc.cst, references);
			else if (insn instanceof InvokeDynamicInsnNode dynamic) {
				for (Object argument : dynamic.bsmArgs) constant(argument, references);
			}
		}
		return references;
	}

	private static void constant(Object constant, List<Reference> references) {
		if (constant instanceof Type type) type(type, references);
		else if (constant instanceof Handle handle) references.add(new Reference(handle.getOwner(), handle.getName(), handle.getDesc()));
	}

	private static void type(Type type, List<Reference> references) {
		Type element = type.getSort() == Type.ARRAY ? type.getElementType() : type;
		if (element.getSort() == Type.OBJECT) references.add(new Reference(element.getInternalName(), null, null));
	}

	/**
	 * A constructor's own {@code this(...)} or {@code super(...)} call: the first {@code <init>} call that doesn't finish an
	 * object made with {@code new}. Null for none.
	 */
	public static MethodInsnNode constructorCall(MethodNode constructor) {
		int unfinished = 0;
		for (AbstractInsnNode insn : constructor.instructions) {
			if (insn.getOpcode() == Opcodes.NEW) {
				unfinished++;
			} else if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESPECIAL && call.name.equals("<init>")) {
				if (unfinished == 0) return call;
				unfinished--;
			}
		}
		return null;
	}

	/** A method and the lambdas of its class that it makes, and theirs. */
	public static List<MethodNode> withLambdas(ClassNode owner, MethodNode method) {
		List<MethodNode> methods = new ArrayList<>(List.of(method));
		for (int i = 0; i < methods.size(); i++) {
			for (AbstractInsnNode insn : methods.get(i).instructions) {
				if (!(insn instanceof InvokeDynamicInsnNode dynamic)) continue;
				for (Object argument : dynamic.bsmArgs) {
					MethodNode lambda = argument instanceof Handle handle ? CanonicalCode.lambda(owner, handle) : null;
					if (lambda != null && !methods.contains(lambda)) methods.add(lambda);
				}
			}
		}
		return methods;
	}
}
