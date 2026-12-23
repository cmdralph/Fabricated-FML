package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.enums.EnumInfo;
import io.github.cmdralph.fabricatedfml.core.enums.EnumPatch;
import io.github.cmdralph.fabricatedfml.core.enums.EnumTable;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.tools.Jars;

class PlatformTablesTest {
	private static void add(Map<String, byte[]> files, String name, String parent, String constructor, String... permitted) {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, parent, null);
		for (String one : permitted) writer.visitPermittedSubclass(one);
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", constructor, null, null);
		method.visitCode();
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitMethodInsn(Opcodes.INVOKESPECIAL, parent, "<init>", "()V", false);
		method.visitInsn(Opcodes.RETURN);
		method.visitMaxs(0, 0);
		method.visitEnd();
		writer.visitEnd();
		files.put(name + ".class", writer.toByteArray());
	}

	@Test
	void findsNewSuperclassesAndOpenedClasses() throws JsonException {
		Map<String, byte[]> game = new TreeMap<>();
		Map<String, byte[]> patched = new TreeMap<>();
		add(game, "g/Same", "java/lang/Object", "()V");
		add(patched, "g/Same", "java/lang/Object", "()V");
		add(game, "g/Moved", "java/lang/Object", "()V");
		add(patched, "g/Moved", "p/Base", "()V");
		add(game, "g/Other", "java/lang/Object", "()V");
		add(patched, "g/Other", "p/Picky", "()V");
		add(game, "g/Same$1", "java/lang/Object", "()V");
		add(patched, "g/Same$1", "p/Base", "()V");
		add(game, "g/Sealed", "java/lang/Object", "()V", "g/Only");
		add(patched, "g/Sealed", "java/lang/Object", "()V");
		add(patched, "p/Base", "java/lang/Object", "()V");
		add(patched, "p/Picky", "java/lang/Object", "(I)V");

		ClassWriter nested = new ClassWriter(0);
		nested.visit(Opcodes.V21, Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, "g/Same$In$New", null, "java/lang/Object", null);
		nested.visitNestHost("g/Same");
		nested.visitEnd();
		patched.put("g/Same$In$New.class", nested.toByteArray());

		PlatformTables.Found found = PlatformTables.shapes(game, Jars.classes(patched),
				"{\"classes\": [], \"left-out\": [], \"added-classes\": [{\"class\": \"g/Same$In$New\", \"side\": \"common\"}]}");
		assertEquals(Map.of("g/Same", List.of("g/Same$In$New")), found.shapes().nested());
		assertEquals(Set.of(), found.interfaces());
		assertEquals(Map.of("g/Moved", "p/Base"), found.shapes().superclasses());
		assertEquals(Set.of("g/Sealed"), found.shapes().unsealed());
		assertEquals(Set.of("g/Other"), found.unfit());
	}

	@Test
	void namesEachClassInAMixinForItsSide() throws JsonException {
		Map<String, byte[]> files = PlatformTables.mixins(new PlatformTables.Found(new ClassShapes(Map.of("g/Both", "p/Base", "g/Screen$Row", "p/Base"), Set.of("g/Face"),
				Map.of("g/Built", List.of("(J)V")), Map.of("g/Host", List.of("g/Host$New"))), Set.of("g/Face"), Set.of()), Set.of("g/Both.class", "g/Built.class", "g/Face.class", "g/Host.class"));
		Map<String, Object> config = Json.parseObject(new String(files.get(PlatformTables.CONFIG), StandardCharsets.UTF_8));
		assertEquals(List.of("g_Both", "g_Built", "g_Face", "g_Host"), config.get("mixins"));
		assertEquals(List.of("g_Screen_Row"), config.get("client"));
		ClassNode mixin = new ClassNode();
		new ClassReader(files.get("io/github/cmdralph/fabricatedfml/neoforge/shapes/g_Screen_Row.class")).accept(mixin, 0);
		assertEquals(List.of("value", List.of(Type.getObjectType("g/Screen$Row"))), mixin.invisibleAnnotations.get(0).values);
		assertTrue(mixin.methods.isEmpty());
		assertEquals(0, mixin.access & Opcodes.ACC_INTERFACE);
		assertTrue((new ClassReader(files.get("io/github/cmdralph/fabricatedfml/neoforge/shapes/g_Face.class")).getAccess() & Opcodes.ACC_INTERFACE) != 0);
	}

	private static final String ENUMS = "net/neoforged/fml/common/asm/enumextension/";

	/** An enum with one constant and these constructors; the platform's is extensible and names its first parameter. */
	private static byte[] kind(boolean extensible, String... constructors) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ENUM | Opcodes.ACC_SUPER, "g/Kind", null, "java/lang/Enum",
				extensible ? new String[] {ENUMS + "IExtensibleEnum"} : null);
		if (extensible) {
			writer.visitAnnotation("L" + ENUMS + "NamedEnum;", false).visitEnd();
			AnnotationVisitor network = writer.visitAnnotation("L" + ENUMS + "NetworkedEnum;", true);
			network.visitEnum("value", "L" + ENUMS + "NetworkedEnum$NetworkCheck;", "CLIENTBOUND");
			network.visitEnd();
		}
		int constant = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM;
		writer.visitField(constant, "FIRST", "Lg/Kind;", null, null).visitEnd();
		for (String descriptor : constructors) {
			MethodVisitor method = writer.visitMethod(Opcodes.ACC_PRIVATE, "<init>", descriptor, null, null);
			if (descriptor.endsWith("J)V")) method.visitAnnotation("L" + ENUMS + "ReservedConstructor;", false).visitEnd();
			method.visitEnd();
		}
		writer.visitEnd();
		return writer.toByteArray();
	}

	@Test
	void listsTheExtensibleEnumsWithTheConstructorsThatAreThere() throws JsonException {
		Map<String, byte[]> game = new TreeMap<>();
		add(game, "g/Other", "java/lang/Object", "()V");
		game.put("g/Kind.class", kind(false, "(Ljava/lang/String;I)V"));
		Map<String, byte[]> patched = new TreeMap<>(game);
		patched.put("g/Kind.class", kind(true, "(Ljava/lang/String;I)V", "(Ljava/lang/String;ILjava/lang/String;)V", "(Ljava/lang/String;II)V",
				"(Ljava/lang/String;IZ)V", "(Ljava/lang/String;IJ)V"));
		String answer = "g/Kind#getExtensionInfo()L" + ENUMS + "ExtensionInfo;";
		String listing = "{\"classes\": [{\"target\": \"g/Kind\", \"methods\": [\"" + answer + "\"], "
				+ "\"constructors\": [\"g/Kind#<init>(Ljava/lang/String;ILjava/lang/String;)V\"]}], "
				+ "\"left-out\": [{\"key\": \"g/Kind#<init>(Ljava/lang/String;IZ)V\", \"reason\": \"by-hand\"}]}";
		EnumTable table = PlatformTables.enums(game, Jars.classes(patched), listing);
		assertEquals(new EnumTable(ENUMS, Map.of("g/Kind", new EnumInfo(Set.of("FIRST"),
				Set.of("(Ljava/lang/String;I)V", "(Ljava/lang/String;ILjava/lang/String;)V", "(Ljava/lang/String;IZ)V"), Set.of("(Ljava/lang/String;II)V"),
				-1, 0, "CLIENTBOUND", EnumPatch.NONE))), table);
		assertThrows(IllegalStateException.class,
				() -> PlatformTables.enums(game, Jars.classes(patched), "{\"classes\": [], \"left-out\": []}"));
	}

	@Test
	void takesConstructorsFromTheListing() throws JsonException {
		assertEquals(Map.of("g/A", List.of("(J)V"), "g/C", List.of("()V")), PlatformTables.constructors("{\"classes\": ["
				+ "{\"target\": \"g/A\", \"constructors\": [\"g/A#<init>(J)V\"]}, {\"target\": \"g/B\", \"constructors\": []}], \"left-out\": ["
				+ "{\"key\": \"g/C#<init>()V\", \"reason\": \"by-hand\"}, {\"key\": \"g/C#x:I\", \"reason\": \"by-hand\"}, {\"key\": \"g/D#<init>()V\", \"reason\": \"unresolved\"}]}"));
		assertThrows(JsonException.class, () -> PlatformTables.constructors("{}"));
		assertThrows(JsonException.class, () -> PlatformTables.constructors("{\"classes\": [{\"target\": \"g/A\"}]}"));
		assertThrows(JsonException.class, () -> PlatformTables.constructors("{\"classes\": [{\"target\": \"g/A\", \"constructors\": [\"g/B#<init>()V\"]}]}"));
	}
}
