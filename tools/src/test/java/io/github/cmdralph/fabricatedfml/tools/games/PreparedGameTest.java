package io.github.cmdralph.fabricatedfml.tools.games;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.tools.NestedClasses;
import io.github.cmdralph.fabricatedfml.tools.SrgNames;

class PreparedGameTest {
	private static final SrgNames NAMES = SrgNames.parse("""
			names 1
			c net/minecraft/Thing net/minecraft/class_1
			c net/minecraft/Thing$1 net/minecraft/class_1$2
			m m_1_ method_10
			x net/minecraft/class_1
			""");

	@Test
	void addedClassesAreNamedAfterTheClassAroundThem() throws Exception {
		Map<String, byte[]> vanilla = classes(node("net/minecraft/class_1"), node("net/minecraft/class_1$2"));
		Map<String, byte[]> patched = classes(node("net/minecraft/class_1"), node("net/minecraft/class_1$2"),
				node("net/minecraft/Thing$Added"), node("net/minecraft/Thing$2"));

		Map<String, byte[]> prepared = PreparedGame.prepare(vanilla, patched, NAMES, "{}");

		// Mojang's second anonymous class isn't Intermediary's.
		assertEquals(Set.of("net/minecraft/class_1.class", "net/minecraft/class_1$2.class", "net/minecraft/class_1$Added.class",
				"net/minecraft/class_1$2_added.class"), prepared.keySet());
		assertEquals("net/minecraft/class_1$Added", NestedClasses.node(prepared.get("net/minecraft/class_1$Added.class"), 0).name);
	}

	@Test
	void lambdasGetTheNamesOfTheGamesTheyArePairedWith() throws Exception {
		ClassNode game = node("net/minecraft/class_1", lambda("method_1"), lambda("method_2"));
		ClassNode platform = node("net/minecraft/class_1", lambda("lambda$a$0"), lambda("method_2"), uses("lambda$a$0"));
		String pairs = """
				{"net/minecraft/class_1": {"paired": {"lambda$a$0()V": "method_1()V"}, "plainOnly": ["method_2()V"],
					"patchedOnly": ["method_2()V"]}}
				""";

		ClassNode prepared = NestedClasses.node(PreparedGame.prepare(classes(game), classes(platform), NAMES, pairs)
				.get("net/minecraft/class_1.class"), 0);

		// One that no pair names doesn't get to be the game's by having its name.
		assertEquals(List.of("method_1", "method_2$ffml", "caller"), prepared.methods.stream().map(method -> method.name).toList());
		Handle made = (Handle) ((InvokeDynamicInsnNode) prepared.methods.get(2).instructions.getFirst()).bsmArgs[0];
		assertEquals("method_1", made.getName());
	}

	@Test
	void pairsThatDontFitTheGamesFail() {
		Map<String, byte[]> vanilla = classes(node("net/minecraft/class_1", lambda("method_1")));
		Map<String, byte[]> patched = classes(node("net/minecraft/class_1", lambda("lambda$a$0")));

		for (String pairs : List.of("not json", "{\"net/minecraft/class_9\": {\"paired\": {}, \"patchedOnly\": []}}",
				"{\"net/minecraft/class_1\": {\"paired\": {\"lambda$a$0()V\": \"method_7()V\"}, \"patchedOnly\": []}}")) {
			assertThrows(IOException.class, () -> PreparedGame.prepare(vanilla, patched, NAMES, pairs), pairs);
		}
	}

	private static MethodNode lambda(String name) {
		MethodNode method = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, name, "()V", null, null);
		method.visitInsn(Opcodes.RETURN);
		return method;
	}

	private static MethodNode uses(String lambda) {
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "caller", "()V", null, null);
		method.visitInvokeDynamicInsn("run", "()Ljava/lang/Runnable;", handle("metafactory"), handle(lambda));
		method.visitInsn(Opcodes.RETURN);
		return method;
	}

	private static Handle handle(String name) {
		return new Handle(Opcodes.H_INVOKESTATIC, "net/minecraft/class_1", name, "()V", false);
	}

	private static ClassNode node(String name, MethodNode... methods) {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
		node.methods.addAll(List.of(methods));
		return node;
	}

	private static Map<String, byte[]> classes(ClassNode... nodes) {
		Map<String, byte[]> files = new TreeMap<>();
		for (ClassNode node : nodes) {
			ClassWriter writer = new ClassWriter(0);
			node.accept(writer);
			files.put(node.name + ".class", writer.toByteArray());
			assertEquals(node.name, new ClassReader(files.get(node.name + ".class")).getClassName());
		}
		return files;
	}
}
