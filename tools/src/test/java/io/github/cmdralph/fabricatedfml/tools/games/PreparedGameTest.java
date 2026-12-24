package io.github.cmdralph.fabricatedfml.tools.games;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Arrays;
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
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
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
	private static final String KIND = "net/minecraft/class_3";
	private static final String VALUES = "[Lnet/minecraft/class_3;";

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

	@Test
	void theExtensibleEnumsOfTheGameGetTheirCreateMethods() throws Exception {
		ClassNode plain = extensible("net/minecraft/class_4", "(Ljava/lang/String;)Lnet/minecraft/class_4;");
		plain.interfaces.clear();
		Map<String, byte[]> game = classes(extensible(KIND, "(Ljava/lang/String;)Lnet/minecraft/class_3;"), plain,
				node("net/minecraft/class_1"));
		Map<String, byte[]> before = new TreeMap<>(game);

		PreparedGame.writeFactories(game, name -> List.of());

		ClassNode kind = NestedClasses.node(game.get(KIND + ".class"), 0);
		MethodNode create = kind.methods.stream().filter(method -> method.name.equals("create")).findFirst().orElseThrow();
		// What adds the constant to the values, which the field may be given again for that.
		assertTrue(Arrays.stream(create.instructions.toArray()).anyMatch(insn -> insn instanceof MethodInsnNode call && call.name.equals("add")));
		assertEquals(0, kind.fields.get(0).access & Opcodes.ACC_FINAL);
		assertArrayEquals(before.get("net/minecraft/class_4.class"), game.get("net/minecraft/class_4.class"));
		assertArrayEquals(before.get("net/minecraft/class_1.class"), game.get("net/minecraft/class_1.class"));
	}

	@Test
	void anEnumThatCantBeExtendedStopsTheBuild() {
		Map<String, byte[]> game = classes(extensible(KIND, "(I)Lnet/minecraft/class_3;"));

		GameException failure = assertThrows(GameException.class, () -> PreparedGame.writeFactories(game, name -> List.of()));

		assertTrue(failure.getMessage().contains("net.minecraft.class_3"), failure.getMessage());
	}

	/** An enum as a patch leaves it: the interface, its values, its constructor and a {@code create} that only throws. */
	private static ClassNode extensible(String name, String create) {
		MethodNode constructor = new MethodNode(Opcodes.ACC_PRIVATE, "<init>", "(Ljava/lang/String;I)V", null, null);
		constructor.visitInsn(Opcodes.RETURN);
		MethodNode factory = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "create", create, null, null);
		factory.visitInsn(Opcodes.ACONST_NULL);
		factory.visitInsn(Opcodes.ATHROW);
		ClassNode type = node(name, constructor, factory);
		type.access |= Opcodes.ACC_ENUM;
		type.superName = "java/lang/Enum";
		type.interfaces.add("net/minecraftforge/common/IExtensibleEnum");
		type.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC, "field_1",
				VALUES.replace("class_3", name.substring(name.lastIndexOf('/') + 1)), null, null));
		return type;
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
