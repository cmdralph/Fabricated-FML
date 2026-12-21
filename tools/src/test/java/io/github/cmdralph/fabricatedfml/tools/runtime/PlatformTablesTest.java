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
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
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
	void findsNewSuperclassesAndOpenedClasses() {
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

		PlatformTables.Found found = PlatformTables.shapes(game, Jars.classes(patched));
		assertEquals(Map.of("g/Moved", "p/Base"), found.shapes().superclasses());
		assertEquals(Set.of("g/Sealed"), found.shapes().unsealed());
		assertEquals(Set.of("g/Other"), found.unfit());
	}

	@Test
	void namesEachClassInAMixinForItsSide() throws JsonException {
		Map<String, byte[]> files = PlatformTables.mixins(new ClassShapes(Map.of("g/Both", "p/Base", "g/Screen$Row", "p/Base"), Set.of()),
				Set.of("g/Built"), Set.of("g/Both.class", "g/Built.class"));
		Map<String, Object> config = Json.parseObject(new String(files.get(PlatformTables.CONFIG), StandardCharsets.UTF_8));
		assertEquals(List.of("g_Both", "g_Built"), config.get("mixins"));
		assertEquals(List.of("g_Screen_Row"), config.get("client"));
		ClassNode mixin = new ClassNode();
		new ClassReader(files.get("io/github/cmdralph/fabricatedfml/neoforge/shapes/g_Screen_Row.class")).accept(mixin, 0);
		assertEquals(List.of("value", List.of(Type.getObjectType("g/Screen$Row"))), mixin.invisibleAnnotations.get(0).values);
		assertTrue(mixin.methods.isEmpty());
	}

	@Test
	void takesMembersFromTheListing() throws JsonException {
		assertEquals(Map.of("g/A", List.of("<init>(J)V", "run(I)V", "count:I")), PlatformTables.additions(
				"{\"classes\": [{\"target\": \"g/A\", \"constructors\": [\"g/A#<init>(J)V\"], "
						+ "\"methods\": [\"g/A#run(I)V\"], \"fields\": [\"g/A#count:I\"]}]}"));
		assertThrows(JsonException.class, () -> PlatformTables.additions("{}"));
		assertThrows(JsonException.class, () -> PlatformTables.additions("{\"classes\": [{\"target\": \"g/A\"}]}"));
	}
}
