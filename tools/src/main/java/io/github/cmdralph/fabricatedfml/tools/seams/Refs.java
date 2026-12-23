package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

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
import org.objectweb.asm.tree.TypeInsnNode;

/** What a method uses, its lambdas and the anonymous classes it brings in counted as part of it. */
final class Refs {
	private Refs() {
	}

	/**
	 * @param inline the class of a constructor call whose methods are part of the caller, such as an anonymous class the
	 *               platform adds; null for any other class
	 */
	static Set<Ref> of(ClassNode owner, MethodNode method, Function<String, ClassNode> inline) {
		Set<Ref> refs = new LinkedHashSet<>();
		read(owner, method, inline, refs, new HashSet<>(), new HashSet<>());
		return refs;
	}

	/** A method that is part of another: itself, its lambdas and those of the anonymous classes it brings in. */
	record Body(ClassNode owner, MethodNode method) {
	}

	static List<Body> bodies(ClassNode owner, MethodNode method, Function<String, ClassNode> inline) {
		Set<Object> seen = new LinkedHashSet<>();
		read(owner, method, inline, new HashSet<>(), new HashSet<>(), seen);
		return seen.stream().filter(Body.class::isInstance).map(Body.class::cast).toList();
	}

	/** The classes a method tests an object for, casts to or names, its lambdas' counted as its own. */
	static Set<String> types(ClassNode owner, MethodNode method, Function<String, ClassNode> inline) {
		Set<String> types = new LinkedHashSet<>();
		read(owner, method, inline, new HashSet<>(), types, new HashSet<>());
		return types;
	}

	private static void read(ClassNode owner, MethodNode method, Function<String, ClassNode> inline, Set<Ref> refs, Set<String> types,
			Set<Object> seen) {
		if (!seen.add(new Body(owner, method))) return;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof MethodInsnNode call) {
				refs.add(new Ref(call.getOpcode(), call.owner, call.name, call.desc));
				if (!call.name.equals("<init>") || call.owner.equals(owner.name)) continue;
				ClassNode anonymous = inline.apply(call.owner);
				if (anonymous == null || !seen.add(anonymous.name)) continue;
				for (MethodNode inner : anonymous.methods) {
					if ((inner.access & Opcodes.ACC_BRIDGE) == 0) read(anonymous, inner, inline, refs, types, seen);
				}
			} else if (insn instanceof TypeInsnNode type && type.getOpcode() != Opcodes.NEW) {
				types.add(type.desc);
			} else if (insn instanceof LdcInsnNode constant && constant.cst instanceof Type type && type.getSort() == Type.OBJECT) {
				types.add(type.getInternalName());
			} else if (insn instanceof FieldInsnNode field) {
				refs.add(new Ref(field.getOpcode(), field.owner, field.name, field.desc));
			} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
				for (Object argument : dynamic.bsmArgs) {
					if (!(argument instanceof Handle handle)) continue;
					MethodNode lambda = lambda(owner, handle);
					if (lambda != null) read(owner, lambda, inline, refs, types, seen);
					else refs.add(new Ref(opcode(handle.getTag()), handle.getOwner(), handle.getName(), handle.getDesc()));
				}
			}
		}
	}

	private static MethodNode lambda(ClassNode owner, Handle handle) {
		if (!handle.getOwner().equals(owner.name)) return null;
		for (MethodNode method : owner.methods) {
			if (method.name.equals(handle.getName()) && method.desc.equals(handle.getDesc())) {
				return (method.access & Opcodes.ACC_SYNTHETIC) != 0 ? method : null;
			}
		}
		return null;
	}

	private static int opcode(int tag) {
		return switch (tag) {
			case Opcodes.H_GETFIELD -> Opcodes.GETFIELD;
			case Opcodes.H_GETSTATIC -> Opcodes.GETSTATIC;
			case Opcodes.H_PUTFIELD -> Opcodes.PUTFIELD;
			case Opcodes.H_PUTSTATIC -> Opcodes.PUTSTATIC;
			case Opcodes.H_INVOKESTATIC -> Opcodes.INVOKESTATIC;
			case Opcodes.H_INVOKEINTERFACE -> Opcodes.INVOKEINTERFACE;
			case Opcodes.H_INVOKEVIRTUAL -> Opcodes.INVOKEVIRTUAL;
			default -> Opcodes.INVOKESPECIAL;
		};
	}
}
