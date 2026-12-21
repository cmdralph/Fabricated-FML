package io.github.cmdralph.fabricatedfml.core.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

class AddedConstructorsTest {
	/** A class with a constructor for each number of int parameters. */
	private static ClassNode node(String name, String constructorsOf, int... parameters) {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
		for (int count : parameters) {
			MethodVisitor method = node.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + "I".repeat(count) + ")V", null, null);
			method.visitCode();
			method.visitLabel(new Label());
			method.visitVarInsn(Opcodes.ALOAD, 0);
			if (count == 0) {
				method.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
			} else {
				for (int i = 1; i < count; i++) method.visitVarInsn(Opcodes.ILOAD, i);
				method.visitMethodInsn(Opcodes.INVOKESPECIAL, constructorsOf, "<init>", "(" + "I".repeat(count - 1) + ")V", false);
			}
			method.visitInsn(Opcodes.RETURN);
			method.visitMaxs(count + 1, count + 1);
			method.visitEnd();
		}
		return node;
	}

	@Test
	void theClassRunsWithTheConstructorsItGets() throws ReflectiveOperationException {
		ClassNode target = node("g/Thing", "g/Thing", 0);
		AddedConstructors.add(target, node(AddedConstructors.carrier("g/Thing"), "g/Thing", 0, 1, 2));
		assertEquals(3, target.methods.size(), "the constructor it had is not there twice");
		assertEquals("()V", target.methods.get(0).desc, "the game's own stays first");

		ClassWriter writer = new ClassWriter(0);
		target.accept(writer);
		Class<?> type = new ClassLoader(null) {
			Class<?> define(byte[] data) {
				return defineClass("g.Thing", data, 0, data.length);
			}
		}.define(writer.toByteArray());
		assertNotNull(type.getConstructor(int.class, int.class).newInstance(1, 2));
	}

	@Test
	void carriersHaveOneNameForEachClass() {
		assertEquals("io/github/cmdralph/fabricatedfml/neoforge/constructors/g_Outer_Inner", AddedConstructors.carrier("g/Outer$Inner"));
	}
}
