package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

class VerificationTest {
	private final Verification verification = new Verification(new ClassIndex(name -> null));

	@Test
	void aVariableNamedTwiceOverTheSameCodeIsFoundAsJavaRefusesIt() {
		byte[] doubled = variables(2);
		String expected = "Two variables i over the same code in run()V";

		assertThrows(ClassFormatError.class, () -> define(doubled));
		assertEquals(expected, verification.check(doubled));
		assertEquals(Set.of(expected), verification.errors(doubled));
	}

	@Test
	void aVariableNamedOncePasses() throws Exception {
		byte[] once = variables(1);

		assertEquals(List.of("run"), Arrays.stream(define(once).getDeclaredMethods()).map(Method::getName).toList());
		assertNull(verification.check(once));
		assertEquals(Set.of(), verification.errors(once));
	}

	private static Class<?> define(byte[] bytes) {
		return new ClassLoader(VerificationTest.class.getClassLoader()) {
			Class<?> define() {
				return defineClass("test.Named", bytes, 0, bytes.length);
			}
		}.define();
	}

	/** A class with a method whose one variable its table has so many times. */
	private static byte[] variables(int times) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/Named", null, "java/lang/Object", null);
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_STATIC, "run", "()V", null, null);
		method.visitCode();
		method.visitInsn(Opcodes.ICONST_0);
		method.visitVarInsn(Opcodes.ISTORE, 0);
		Label start = new Label();
		method.visitLabel(start);
		method.visitIincInsn(0, 1);
		Label end = new Label();
		method.visitLabel(end);
		method.visitInsn(Opcodes.RETURN);
		for (int i = 0; i < times; i++) method.visitLocalVariable("i", "I", null, start, end, 0);
		method.visitMaxs(1, 1);
		method.visitEnd();
		writer.visitEnd();
		return writer.toByteArray();
	}
}
