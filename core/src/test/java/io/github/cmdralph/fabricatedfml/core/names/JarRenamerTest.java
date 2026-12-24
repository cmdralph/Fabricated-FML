package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class JarRenamerTest {
	private static final Names NAMES = Names.parse("""
			names 1
			c game/Side game/class_1
			c game/Living game/class_2
			m m_1_ method_1
			m f_1_ field_1
			o game/Side UP field_7
			o game/Side add (I)V method_30
			o game/Living add (I)V add
			""");
	/** What is outside the jar: a class of another mod that is a side. */
	private static final Names.Supertypes OUTSIDE = type -> type.equals("lib/Base") ? List.of("game/Side") : List.of();

	@TempDir
	Path folder;

	private record Renamed(Map<String, byte[]> entries, JarRenamer.Report report, byte[] jar) {
		ClassNode node(String entry) {
			ClassNode node = new ClassNode();
			new ClassReader(entries.get(entry)).accept(node, 0);
			return node;
		}

		String text(String entry) {
			return new String(entries.get(entry), StandardCharsets.UTF_8);
		}
	}

	private Renamed rename(TestJars jar, String... configs) throws IOException {
		Path in = jar.write(folder.resolve("in.jar"));
		byte[] before = Files.readAllBytes(in);
		Path out = folder.resolve("out.jar");
		JarRenamer.Report report;
		try (SafeArchive archive = SafeArchive.open(in, ArchiveLimits.DEFAULTS)) {
			report = JarRenamer.rename(archive, out, NAMES, OUTSIDE, List.of(configs), List.of("META-INF/accesstransformer.cfg", "META-INF/none.cfg"));
		}
		assertArrayEquals(before, Files.readAllBytes(in));
		try (JarFile written = new JarFile(out.toFile())) {
			Map<String, byte[]> entries = written.stream().filter(entry -> !entry.isDirectory()).collect(Collectors.toMap(entry -> entry.getName(), entry -> {
				try {
					return written.getInputStream(entry).readAllBytes();
				} catch (IOException e) {
					throw new AssertionError(e);
				}
			}));
			return new Renamed(entries, report, Files.readAllBytes(out));
		}
	}

	private static ClassWriter type(String name, String superName) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, null);
		return writer;
	}

	/** A method that reads {@code owner.UP} and calls {@code owner.add(int)}. */
	private static void use(ClassWriter writer, String... owners) {
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "use", "()V", null, null);
		method.visitCode();
		for (String owner : owners) {
			method.visitFieldInsn(Opcodes.GETSTATIC, owner, "UP", "Lgame/Side;");
			method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, "add", "(I)V", false);
		}
		method.visitInsn(Opcodes.RETURN);
		method.visitMaxs(3, 1);
		method.visitEnd();
	}

	private static List<String> used(ClassNode node) {
		MethodNode use = node.methods.stream().filter(method -> method.name.equals("use")).findAny().orElseThrow();
		return List.of(use.instructions.toArray()).stream().map(instruction -> instruction instanceof FieldInsnNode field ? field.name
				: instruction instanceof MethodInsnNode call ? call.name : null).filter(name -> name != null).toList();
	}

	private static byte[] bytes(ClassWriter writer) {
		writer.visitEnd();
		return writer.toByteArray();
	}

	/** A mixin of the side with a prefixed shadow, which it calls, and an injector that names its target by refmap. */
	private static byte[] mixin(String name, String superName) {
		ClassWriter writer = type(name, superName);
		AnnotationVisitor mixin = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
		AnnotationVisitor targets = mixin.visitArray("targets");
		targets.visit(null, "Side");
		targets.visitEnd();
		mixin.visitEnd();
		MethodVisitor shadow = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "shadow$add", "(I)V", null, null);
		shadow.visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", true).visitEnd();
		shadow.visitEnd();
		MethodVisitor inject = writer.visitMethod(Opcodes.ACC_PUBLIC, "use", "()V", null, null);
		AnnotationVisitor annotation = inject.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
		AnnotationVisitor methods = annotation.visitArray("method");
		methods.visit(null, "m_1_");
		methods.visitEnd();
		annotation.visitEnd();
		inject.visitCode();
		inject.visitVarInsn(Opcodes.ALOAD, 0);
		inject.visitInsn(Opcodes.ICONST_0);
		inject.visitMethodInsn(Opcodes.INVOKEVIRTUAL, name, "shadow$add", "(I)V", false);
		inject.visitFieldInsn(Opcodes.GETSTATIC, name, "UP", "Lgame/Side;");
		inject.visitInsn(Opcodes.RETURN);
		inject.visitMaxs(3, 1);
		inject.visitEnd();
		return bytes(writer);
	}

	@Test
	void mixinsBelongToTheirTargetsAndTheirRefmapsAreRenamed() throws IOException {
		Renamed renamed = rename(TestJars.create()
				.text("mod.mixins.json", "{\"package\": \"mod\", \"mixins\": [\"Mixin\"], \"refmap\": \"mod.refmap.json\"}")
				.text("other.mixins.json", "{\"package\": \"mod\"}")
				.text("mod.refmap.json", "{\"mappings\": {\"mod/Mixin\": {\"m_1_\": \"Lgame/Side;m_1_()V\", \"Side\": \"game/Side\"}}}")
				.text("mixin.refmap.json", "{\"mappings\": {\"mod/Other\": {\"a\": \"m_1_\"}}}")
				.bytes("mod/Mixin.class", mixin("mod/Mixin", "java/lang/Object"))
				.bytes("mod/Child.class", mixin("mod/Child", "mod/Mixin")), "mod.mixins.json", "other.mixins.json", "gone.mixins.json");
		ClassNode node = renamed.node("mod/Mixin.class");
		assertEquals(List.of("Side"), MixinShape.value(node.invisibleAnnotations.get(0), "targets"));
		assertEquals("shadow$method_30", node.methods.get(0).name);
		assertEquals(List.of("m_1_"), MixinShape.value(node.methods.get(1).visibleAnnotations.get(0), "method"));
		assertEquals(List.of("shadow$method_30", "field_7"), used(node));
		// Without the refmap its target is no class anyone knows, and the selector is a name on its own.
		ClassNode child = renamed.node("mod/Child.class");
		assertEquals(List.of("method_1"), MixinShape.value(child.methods.get(1).visibleAnnotations.get(0), "method"));
		assertEquals("{\"mappings\":{\"mod/Mixin\":{\"m_1_\":\"Lgame/class_1;method_1()V\",\"Side\":\"game/class_1\"}}}",
				renamed.text("mod.refmap.json"));
		assertEquals("{\"mappings\":{\"mod/Other\":{\"a\":\"method_1\"}}}", renamed.text("mixin.refmap.json"));
		assertEquals(Map.of(), renamed.report().unrenamed());
	}

	@Test
	void aShadowThatTheTargetsOfAMixinCallDifferentlyIsReported() throws IOException {
		ClassWriter mixin = type("mod/Both", "java/lang/Object");
		AnnotationVisitor targets = mixin.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false).visitArray("value");
		targets.visit(null, Type.getObjectType("game/Side"));
		targets.visit(null, Type.getObjectType("game/Living"));
		targets.visitEnd();
		mixin.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "add", "(I)V", null, null).visitEnd();
		Renamed renamed = rename(TestJars.create().bytes("mod/Both.class", bytes(mixin)));
		assertEquals(Set.of("mod/Both.class"), renamed.report().doubtful().keySet());
		assertEquals("add is method_30 in one target and add in another, and is written once", renamed.report().doubtful().get("mod/Both.class"));
		assertEquals(Map.of(), renamed.report().unrenamed());
	}

	@Test
	void theJarsOwnClassesComeFirstAndThoseOutsideAreReported() throws IOException {
		ClassWriter user = type("mod/User", "java/lang/Object");
		use(user, "mod/Mine", "lib/Base", "mod/Plain");
		Renamed renamed = rename(TestJars.create()
				.bytes("mod/User.class", bytes(user))
				.bytes("mod/Mine.class", bytes(type("mod/Mine", "lib/Base")))
				.bytes("mod/Plain.class", bytes(type("mod/Plain", "java/lang/Object"))));
		assertEquals(List.of("field_7", "method_30", "field_7", "method_30", "UP", "add"), used(renamed.node("mod/User.class")));
		// Nothing above the class that has the row is asked for.
		assertEquals(Set.of("lib/Base", "java/lang/Object"), renamed.report().outside());
	}

	@Test
	void classesMoveAndTheRestIsCopiedWithoutTheSignature() throws IOException {
		byte[] data = {0, 1, (byte) 0xc3, -1};
		TestJars jar = TestJars.create()
				.text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\nName: game/Side.class\r\nSHA-256-Digest: abc\r\n\r\n")
				.text("META-INF/MOD.SF", "Signature-Version: 1.0\r\n")
				.text("META-INF/MOD.RSA", "block")
				.text("META-INF/accesstransformer.cfg", "public game.Side f_1_ # \u00e9\n")
				.text("META-INF/other.cfg", "public game.Side f_1_\n")
				.bytes("data/m_1_.bin", data)
				.bytes("game/Side.class", bytes(type("game/Side", "java/lang/Object")))
				.bytes("META-INF/versions/17/game/Living.class", bytes(type("game/Living", "game/Side")))
				.bytes("META-INF/jarjar/inner.jar", data);
		Renamed renamed = rename(jar);
		assertEquals(Set.of("META-INF/MANIFEST.MF", "META-INF/accesstransformer.cfg", "META-INF/other.cfg", "data/m_1_.bin", "game/class_1.class",
				"META-INF/versions/17/game/class_2.class", "META-INF/jarjar/inner.jar"), renamed.entries().keySet());
		assertEquals("Manifest-Version: 1.0\r\n\r\n", renamed.text("META-INF/MANIFEST.MF"));
		assertEquals("public game.class_1 field_1 # \u00e9\n", renamed.text("META-INF/accesstransformer.cfg"));
		assertEquals("public game.Side f_1_\n", renamed.text("META-INF/other.cfg"));
		assertArrayEquals(data, renamed.entries().get("data/m_1_.bin"));
		assertEquals("game/class_1", renamed.node("META-INF/versions/17/game/class_2.class").superName);
		assertArrayEquals(renamed.jar(), rename(jar).jar());
	}

	@Test
	void aClassThatIsOnlyThereForThisJavaIsAMixinLikeAnyOther() throws IOException {
		Renamed renamed = rename(TestJars.create()
				.text("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMulti-Release: true\r\n\r\n")
				.text("mod.mixins.json", "{\"refmap\": \"mod.refmap.json\"}")
				.text("mod.refmap.json", "{\"mappings\": {\"mod/Mixin\": {\"Side\": \"game/Side\"}}}")
				.bytes("META-INF/versions/17/mod/Mixin.class", mixin("mod/Mixin", "java/lang/Object")), "mod.mixins.json");
		assertEquals(List.of("shadow$method_30", "field_7"), used(renamed.node("META-INF/versions/17/mod/Mixin.class")));
	}

	@Test
	void whatCannotBeRenamedStaysAndIsReported() throws IOException {
		byte[] broken = {(byte) 0xca, (byte) 0xfe, (byte) 0xba, (byte) 0xbe, 0, 0, 0, 61, 9};
		ClassWriter twice = type("mod/Twice", "game/Side");
		for (String name : List.of("m_1_", "method_1")) twice.visitMethod(Opcodes.ACC_ABSTRACT, name, "()V", null, null).visitEnd();
		ClassWriter deep = type("mod/Deep", "java/lang/Object");
		deep.visitField(0, "list", "Ljava/util/List;", "L" + "a<L".repeat(20_000), null).visitEnd();
		byte[] twiceBytes = bytes(twice);
		byte[] deepBytes = bytes(deep);
		byte[] mixin = mixin("mod/Other", "java/lang/Object");
		Renamed renamed = rename(TestJars.create()
				.bytes("game/Side.class", broken)
				.bytes("mod/Twice.class", twiceBytes)
				.bytes("mod/Deep.class", deepBytes)
				.bytes("mod/Misplaced.class", mixin)
				.bytes("mod/Fine.class", bytes(type("mod/Fine", "game/Side")))
				.text("mod.mixins.json", "{\"refmap\": \"mod.refmap.json\"}")
				.text("mod.refmap.json", "{"), "mod.mixins.json");
		assertEquals(Set.of("game/Side.class", "mod/Twice.class", "mod/Deep.class", "mod/Misplaced.class", "mod.refmap.json"),
				renamed.report().unrenamed().keySet());
		assertArrayEquals(broken, renamed.entries().get("game/Side.class"));
		assertArrayEquals(twiceBytes, renamed.entries().get("mod/Twice.class"));
		assertArrayEquals(deepBytes, renamed.entries().get("mod/Deep.class"));
		assertTrue(renamed.report().unrenamed().get("mod/Twice.class").contains("same name"));
		assertEquals("game/class_1", renamed.node("mod/Fine.class").superName);
	}

	@Test
	void aStepChangesAndLeavesOutClassesByTheNamesOfTheCopy() throws IOException {
		Path in = TestJars.create().bytes("game/Side.class", bytes(type("game/Side", "java/lang/Object")))
				.bytes("mod/Gone.class", bytes(type("mod/Gone", "java/lang/Object"))).text("kept.txt", "x").write(folder.resolve("in.jar"));
		List<String> told = new ArrayList<>();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (SafeArchive archive = SafeArchive.open(in, ArchiveLimits.DEFAULTS)) {
			JarRenamer.rename(archive, out, NAMES, OUTSIDE, List.of(), List.of(), (entry, data) -> {
				told.add(entry);
				return entry.equals("mod/Gone.class") ? null : new byte[] {1};
			});
		}
		assertEquals(Set.of("game/class_1.class", "mod/Gone.class"), Set.copyOf(told));
		Path copy = Files.write(folder.resolve("copy.jar"), out.toByteArray());
		try (SafeArchive archive = SafeArchive.open(copy, ArchiveLimits.DEFAULTS)) {
			assertArrayEquals(new byte[] {1}, archive.read("game/class_1.class"));
			assertNull(archive.read("mod/Gone.class"));
			assertArrayEquals(new byte[] {'x'}, archive.read("kept.txt"));
		}
	}

	@Test
	void twoEntriesThatWouldBeOneRefuseTheJar() {
		TestJars jar = TestJars.create()
				.bytes("game/Side.class", bytes(type("game/Side", "java/lang/Object")))
				.bytes("game/class_1.class", bytes(type("game/class_1", "java/lang/Object")));
		assertThrows(ArchiveException.class, () -> rename(jar));
		assertFalse(Files.exists(folder.resolve("out.jar")));
	}

	@Test
	void foldersWithoutEndRefuseTheJar() {
		TestJars jar = TestJars.create();
		for (int i = 0; i < 300; i++) jar.text(i + "/" + "a/".repeat(500) + "a", "");
		assertThrows(ArchiveException.class, () -> rename(jar));
	}
}
