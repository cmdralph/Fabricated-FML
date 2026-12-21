package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

class RuntimeJarTest {
	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static byte[] caller(String owner) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "a/Caller", null, "java/lang/Object", null);
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_STATIC, "call", "(L" + owner + ";)V", null, null);
		method.visitCode();
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, "find", "()V", false);
		method.visitInsn(Opcodes.RETURN);
		method.visitMaxs(1, 1);
		method.visitEnd();
		writer.visitEnd();
		return writer.toByteArray();
	}

	@Test
	void oursWinDropsGoAndServicesJoin() {
		Rules rules = Rules.parse(List.of("drop a/", "keep a/Kept.txt", "drop c.txt # why"));
		Map<String, byte[]> first = Map.of("a/Gone.txt", bytes("1"), "a/Kept.txt", bytes("2"), "b.txt", bytes("theirs"), "c.txt", bytes("3"),
				"META-INF/services/S", bytes("z.Z\n# comment\n"));
		Map<String, byte[]> second = Map.of("META-INF/services/S", bytes("y.Y # why"));
		Map<String, byte[]> merged = RuntimeJar.merge(Map.of("b.txt", bytes("ours")), List.of(first, second), rules);
		assertEquals(Set.of("a/Kept.txt", "b.txt", "META-INF/services/S"), merged.keySet());
		assertArrayEquals(bytes("ours"), merged.get("b.txt"));
		assertArrayEquals(bytes("y.Y\nz.Z\n"), merged.get("META-INF/services/S"));
	}

	@Test
	void callsGoToTheRedirect() {
		byte[] other = caller("b/Other");
		Map<String, byte[]> merged = RuntimeJar.merge(Map.of(), List.of(Map.of("a/Caller.class", caller("b/Layer"), "a/Other.class", other)),
				Rules.parse(List.of("redirect b/Layer.find()V c/Ours.find")));
		ClassNode node = new ClassNode();
		new ClassReader(merged.get("a/Caller.class")).accept(node, 0);
		MethodInsnNode call = (MethodInsnNode) node.methods.get(0).instructions.get(1);
		assertEquals("c/Ours.find(Lb/Layer;)V " + Opcodes.INVOKESTATIC, call.owner + "." + call.name + call.desc + " " + call.getOpcode());
		assertSame(other, merged.get("a/Other.class"));
	}

	@Test
	void surprisesFail() {
		assertThrows(IllegalStateException.class, () -> RuntimeJar.merge(Map.of(), List.of(Map.of()), Rules.parse(List.of("drop a/"))));
		assertThrows(IllegalStateException.class, () -> RuntimeJar.merge(Map.of(), List.of(Map.of("a", bytes("1")), Map.of("a", bytes("2"))), Rules.parse(List.of())));
		assertThrows(IllegalArgumentException.class, () -> Rules.parse(List.of("forget a")));
	}
}
