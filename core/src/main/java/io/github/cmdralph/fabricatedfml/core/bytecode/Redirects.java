package io.github.cmdralph.fabricatedfml.core.bytecode;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Sends calls in a class, and its questions for the type of an object, to static methods that stand in for them. */
public final class Redirects {
	/** Where a call goes. */
	@FunctionalInterface
	public interface Targets {
		/**
		 * @return the {@code owner.name} of the static method that takes the call, the receiver first if it has one, or null
		 *         to leave the call as it is
		 */
		String of(String owner, String name, String descriptor);

		/**
		 * @return the {@code owner.name} of the static method that says of any object whether it is of a type, or null to
		 *         leave the question as it is
		 */
		default String ofCheck(String type) {
			return null;
		}
	}

	private Redirects() {
	}

	/** The class with its calls and questions redirected, or {@code data} itself when none of them is. */
	public static byte[] apply(byte[] data, Targets targets) {
		ClassReader reader = new ClassReader(data);
		boolean[] changed = {false};
		ClassWriter writer = new ClassWriter(reader, 0);
		reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
				return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, descriptor, signature, exceptions)) {
					@Override
					public void visitMethodInsn(int opcode, String owner, String called, String desc, boolean isInterface) {
						String target = opcode == Opcodes.INVOKESPECIAL ? null : targets.of(owner, called, desc);
						if (target == null) super.visitMethodInsn(opcode, owner, called, desc, isInterface);
						else call(target, opcode == Opcodes.INVOKESTATIC ? desc : "(L" + owner + ";" + desc.substring(1));
					}

					@Override
					public void visitTypeInsn(int opcode, String type) {
						String target = opcode == Opcodes.INSTANCEOF ? targets.ofCheck(type) : null;
						if (target == null) super.visitTypeInsn(opcode, type);
						else call(target, "(Ljava/lang/Object;)Z");
					}

					private void call(String target, String desc) {
						changed[0] = true;
						int dot = target.lastIndexOf('.');
						super.visitMethodInsn(Opcodes.INVOKESTATIC, target.substring(0, dot), target.substring(dot + 1), desc, false);
					}
				};
			}
		}, 0);
		return changed[0] ? writer.toByteArray() : data;
	}

	/** {@link #apply} for a class of a mod's: one that is too large or broken to be rewritten stays as it is. */
	public static byte[] applyIfSafe(byte[] data, Targets targets) {
		if (data.length > ClassBytesSource.MAX_PARSED || !ClassLimits.allow(data)) return data;
		try {
			return apply(data, targets);
		} catch (RuntimeException | StackOverflowError e) {
			return data;
		}
	}
}
