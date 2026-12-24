package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/** What is made of Forge's inputs before the generators read them. */
class ForgeInputsTest {
	private static final String TABLE = """
			names 1
			c net/minecraft/Thing net/minecraft/class_1
			c net/minecraft/Thing$1 net/minecraft/class_1$2
			c net/minecraft/Level net/minecraft/class_2
			m m_1_ method_10
			m m_2_ method_20
			m f_1_ field_10
			o net/minecraft/class_1 m_3_ (I)V method_30
			""";
	private static final String NO_LAMBDAS = "{}";

	@TempDir
	Path folder;

	private static final SrgNames NAMES = SrgNames.parse(TABLE);

	@Test
	void namesAreReadBackwards() {
		assertEquals("net/minecraft/Thing", NAMES.type("net/minecraft/class_1"));
		assertEquals("net/minecraft/Thing$Added", NAMES.type("net/minecraft/class_1$Added"));
		assertEquals("net/minecraftforge/Hook", NAMES.type("net/minecraftforge/Hook"));
		assertEquals("net/minecraft/class_1$Added", NAMES.game("net/minecraft/Thing$Added"));
		assertEquals(Set.of("m_1_"), NAMES.method("method_10"));
		assertEquals(Set.of("m_3_"), NAMES.method("method_30"));
		assertEquals(Set.of("f_1_"), NAMES.field("field_10"));
		assertEquals(Set.of("getThing"), NAMES.method("getThing"));
		assertEquals(Type.getType("[[Lnet/minecraft/Level;"), NAMES.source(Type.getType("[[Lnet/minecraft/class_2;")));
		assertTrue(NAMES.knows("m_3_"));
		assertFalse(NAMES.knows("m_9_"));
	}

	@Test
	void aNameOfTheGamesThatNoPatchCanWriteFails() {
		assertThrows(IllegalStateException.class, () -> NAMES.method("method_99"));
		assertThrows(IllegalStateException.class, () -> NAMES.field("field_99"));
		assertThrows(IllegalArgumentException.class, () -> SrgNames.parse("not a table"));
	}

	@Test
	void patchesAreReadWithTheirOwnNames() {
		PatchText text = PatchText.parse("""
				@@ -1 +1 @@
				+	public Level m_1_(Thing other, Level[] all) {
				+		return all[0];
				+	}
				+	private int f_1_ = 3;
				+	public Thing(Level level) {
				+		f_1_ = 1;
				+	}
				""", NAMES);

		assertTrue(text.writesMethod("method_10", "(Lnet/minecraft/class_1;[Lnet/minecraft/class_2;)Lnet/minecraft/class_2;"));
		assertFalse(text.writesMethod("method_20", "(Lnet/minecraft/class_1;[Lnet/minecraft/class_2;)Lnet/minecraft/class_2;"));
		assertTrue(text.writesField("field_10"));
		assertTrue(text.declaresValue("field_10"));
		assertTrue(text.assigns("field_10"));
		assertNotNull(text.constructor("net/minecraft/class_1", new Type[] {Type.getObjectType("net/minecraft/class_2")}));
		assertNull(text.constructor("net/minecraft/class_2", new Type[] {Type.getObjectType("net/minecraft/class_2")}));
	}

	@Test
	void addedClassesAreNamedAfterTheClassAroundThem() throws Exception {
		Map<String, byte[]> vanilla = classes(node("net/minecraft/class_1"), node("net/minecraft/class_1$2"));
		Map<String, byte[]> patched = classes(node("net/minecraft/class_1"), node("net/minecraft/class_1$2"),
				node("net/minecraft/Thing$Added"), node("net/minecraft/Thing$2"));

		Map<String, byte[]> prepared = ForgeGame.prepare(vanilla, patched, NAMES, NO_LAMBDAS);

		// Mojang's second anonymous class isn't Intermediary's.
		assertEquals(Set.of("net/minecraft/class_1.class", "net/minecraft/class_1$2.class", "net/minecraft/class_1$Added.class",
				"net/minecraft/class_1$2_added.class"), prepared.keySet());
		assertEquals("net/minecraft/class_1$Added", NestedClasses.node(prepared.get("net/minecraft/class_1$Added.class"), 0).name);
	}

	@Test
	void lambdasGetTheNamesOfTheGamesTheyArePairedWith() throws Exception {
		ClassNode game = node("net/minecraft/class_1", lambda("method_1", "()V"), lambda("method_2", "()V"));
		ClassNode platform = node("net/minecraft/class_1", lambda("lambda$a$0", "()V"), lambda("method_2", "()V"), uses("lambda$a$0"));
		String pairs = """
				{"net/minecraft/class_1": {"paired": {"lambda$a$0()V": "method_1()V"}, "plainOnly": ["method_2()V"],
					"patchedOnly": ["method_2()V"]}}
				""";

		ClassNode prepared = NestedClasses.node(ForgeGame.prepare(classes(game), classes(platform), NAMES, pairs)
				.get("net/minecraft/class_1.class"), 0);

		// One that no pair names doesn't get to be the game's by having its name.
		assertEquals(List.of("method_1", "method_2$ffml", "caller"), prepared.methods.stream().map(method -> method.name).toList());
		Handle made = (Handle) ((org.objectweb.asm.tree.InvokeDynamicInsnNode) prepared.methods.get(2).instructions.getFirst()).bsmArgs[0];
		assertEquals("method_1", made.getName());
	}

	@Test
	void pairsThatDontFitTheGamesFail() {
		Map<String, byte[]> vanilla = classes(node("net/minecraft/class_1", lambda("method_1", "()V")));
		Map<String, byte[]> patched = classes(node("net/minecraft/class_1", lambda("lambda$a$0", "()V")));

		for (String pairs : List.of("not json", "{\"net/minecraft/class_9\": {\"paired\": {}, \"patchedOnly\": []}}",
				"{\"net/minecraft/class_1\": {\"paired\": {\"lambda$a$0()V\": \"method_7()V\"}, \"patchedOnly\": []}}")) {
			assertThrows(IOException.class, () -> ForgeGame.prepare(vanilla, patched, NAMES, pairs), pairs);
		}
	}

	@Test
	void patchesThatNameWhatCantBeFoundFail() throws Exception {
		ClassNode type = node("net/minecraft/class_1");
		// The platform keeps an SRG name of its own for this one.
		type.fields.add(new FieldNode(Opcodes.ACC_STATIC, "f_5_", "I", null, null));
		Map<String, byte[]> patched = classes(type);
		patch("net/minecraft/Thing", "+	int x = f_5_ + f_1_;\n-	int y = m_8_();\n");
		ForgeGame.checkPatches(folder, patched, NAMES);

		patch("net/minecraft/Thing", "+	int x = f_6_;\n");
		assertTrue(assertThrows(IOException.class, () -> ForgeGame.checkPatches(folder, patched, NAMES)).getMessage().contains("f_6_"));

		patch("net/minecraft/Thing", "+	int x = f_1_;\n");
		patch("net/minecraft/Gone", "+	int x;\n");
		assertTrue(assertThrows(IOException.class, () -> ForgeGame.checkPatches(folder, patched, NAMES)).getMessage()
				.contains("net/minecraft/Gone"));
		assertThrows(IOException.class, () -> ForgeGame.checkPatches(Files.createDirectory(folder.resolve("empty")), patched, NAMES));
	}

	@Test
	void aGeneratorTakesOnePlatform() {
		for (List<String> arguments : List.of(List.of("--patched", "a.jar"), List.of("--neoforge", "a.jar", "--forge", "b.jar"))) {
			Options options = Options.parse(arguments, Set.of("patched", "neoforge", "forge"));

			assertThrows(IllegalArgumentException.class, () -> PlatformInputs.read(options, Map.of()));
		}
	}

	@Test
	void aMethodThatAsksAGetterForAFieldIsFound() {
		Map<String, byte[]> vanilla = Fixtures.compile(Map.of("net/minecraft/Biome", """
				package net.minecraft;
				public class Biome {
					private String climate;
					public int asked() { return climate.length(); }
					public int kept() { return climate.length() + 1; }
					public int both() { return climate.length() + climate().length(); }
					private String climate() { return climate; }
				}
				"""), Map.of());
		Map<String, byte[]> patched = Fixtures.compile(Map.of("net/minecraft/Biome", """
				package net.minecraft;
				public class Biome {
					private String climate;
					public int asked() { return climate().length(); }
					public int kept() { return climate.length() + 2; }
					public int both() { return climate.length() + climate().length(); }
					private String climate() { return climate; }
				}
				"""), Map.of());

		assertEquals(Set.of("net/minecraft/Biome#asked()I"), FieldGetters.asked(vanilla, patched));
	}

	@Test
	void forgesInterfacesAreReadOffThePatchedClasses() throws Exception {
		Map<String, byte[]> vanilla = Fixtures.compile(Map.of("net/minecraft/Thing", """
				package net.minecraft;
				public class Thing implements Runnable {
					int hidden;
					public void run() {}
				}
				"""), Map.of());
		Map<String, byte[]> patched = Fixtures.compile(Map.of("net/minecraft/Thing", """
				package net.minecraft;
				public class Thing implements net.minecraftforge.Extension<Thing> {
					int hidden;
					public void run() {}
				}
				""", "net/minecraftforge/Extension", """
				package net.minecraftforge;
				public interface Extension<T> {}
				"""), Map.of());
		Map<String, byte[]> forge = Map.of("META-INF/accesstransformer.cfg",
				"public net.minecraft.Thing hidden\n".getBytes(StandardCharsets.UTF_8));
		PlatformKind kind = PlatformKind.forge(NAMES);

		PlatformTweaks.Result result = PlatformTweaks.read(kind, vanilla, patched, forge);

		String written = result.tweaks().write(kind.namespace());
		assertTrue(written.lines().findFirst().orElseThrow().endsWith("intermediary"), written);
		assertTrue(written.contains("inject-interface\tnet/minecraft/Thing\tnet/minecraftforge/Extension<Lnet/minecraft/Thing;>"), written);
		assertTrue(written.contains("accessible\tfield\tnet/minecraft/Thing\thidden"), written);
		assertEquals(Map.of("net/minecraft/Thing", List.of("net/minecraftforge/Extension<Lnet/minecraft/Thing;>")),
				PlatformTweaks.injected(kind, vanilla, patched, forge));
		assertTrue(result.notes().stream().anyMatch(note -> note.contains("java/lang/Runnable")), result.notes().toString());
	}

	@Test
	void lambdasAndSwitchTablesAreKnownByMoreThanTheirNames() {
		MethodNode bridge = lambda("method_3", "()V");
		bridge.access |= Opcodes.ACC_BRIDGE;
		ClassNode type = node("net/minecraft/class_1", lambda("method_1", "()V"), lambda("other", "()V"), bridge);
		assertNotNull(CanonicalCode.lambda(type, handle("method_1")));
		assertNull(CanonicalCode.lambda(type, handle("other")));
		assertNull(CanonicalCode.lambda(type, handle("method_3")));

		ClassNode table = node("net/minecraft/class_1$1");
		table.access |= Opcodes.ACC_SYNTHETIC;
		table.fields.add(new FieldNode(Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC, "field_1", "[I", null, null));
		assertTrue(NestedClasses.isSwitchMap(table));
		table.fields.add(new FieldNode(Opcodes.ACC_STATIC, "count", "I", null, null));
		assertFalse(NestedClasses.isSwitchMap(table));
	}

	private static Handle handle(String name) {
		return new Handle(Opcodes.H_INVOKESTATIC, "net/minecraft/class_1", name, "()V", false);
	}

	private static MethodNode lambda(String name, String desc) {
		MethodNode method = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, name, desc, null, null);
		method.visitInsn(Opcodes.RETURN);
		return method;
	}

	private static MethodNode uses(String lambda) {
		MethodNode method = new MethodNode(Opcodes.ACC_STATIC, "caller", "()V", null, null);
		method.visitInvokeDynamicInsn("run", "()Ljava/lang/Runnable;", handle("metafactory"), handle(lambda));
		method.visitInsn(Opcodes.RETURN);
		return method;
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

	private void patch(String type, String lines) throws IOException {
		Path file = folder.resolve(type + ".java.patch");
		Files.createDirectories(file.getParent());
		Files.writeString(file, "@@ -1 +1 @@\n" + lines);
	}
}
