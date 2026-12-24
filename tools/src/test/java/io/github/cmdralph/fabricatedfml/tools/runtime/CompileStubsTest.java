package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

class CompileStubsTest {
	/** @param target what the class is a mixin of, or null */
	static byte[] type(String name, String target, List<String> fields, Map<String, Integer> methods) {
		return type(name, target, null, fields, methods);
	}

	/** A class, or a mixin when it has a target, with the priority it names. */
	static byte[] type(String name, String target, Integer priority, List<String> fields, Map<String, Integer> methods) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
		if (target != null) {
			var annotation = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
			var list = annotation.visitArray("value");
			list.visit(null, Type.getObjectType(target));
			list.visitEnd();
			if (priority != null) annotation.visit("priority", priority);
			annotation.visitEnd();
		}
		for (String field : fields) writer.visitField(Opcodes.ACC_PUBLIC, field, "I", null, null).visitEnd();
		methods.forEach((method, access) -> {
			int desc = method.indexOf('(');
			var code = writer.visitMethod(access, method.substring(0, desc), method.substring(desc), null, null);
			code.visitCode();
			code.visitInsn(Opcodes.ACONST_NULL);
			code.visitInsn(Opcodes.ATHROW);
			code.visitMaxs(1, 9);
			code.visitEnd();
		});
		writer.visitEnd();
		return writer.toByteArray();
	}

	@Test
	void theGamesClassGetsWhatTheRecipesAdd() {
		Map<String, byte[]> game = Map.of("g/A.class", type("g/A", null, List.of("old"), Map.of("<init>()V", Opcodes.ACC_PUBLIC)),
				"g/B.class", type("g/B", null, List.of(), Map.of()));
		Map<String, Integer> methods = new LinkedHashMap<>();
		// The recipe for one of the game's methods, which is as it was.
		methods.put("<init>()V", Opcodes.ACC_PRIVATE);
		methods.put("<init>(J)V", Opcodes.ACC_PROTECTED);
		methods.put("<clinit>()V", Opcodes.ACC_STATIC);
		methods.put("make()Lg/A;", Opcodes.ACC_STATIC);
		methods.put("ffml$member$0()V", Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC);
		Map<String, byte[]> stubs = CompileStubs.stubs(Map.of("g/A.recipe", type("g/A", null, List.of("old", "added"), methods)), Map.of(), Map.of(),
				game);
		assertEquals(Set.of("g/A.class"), stubs.keySet());
		ClassNode node = new ClassNode();
		new ClassReader(stubs.get("g/A.class")).accept(node, 0);
		assertEquals(List.of("old", "added"), node.fields.stream().map(field -> field.name).toList());
		assertEquals(List.of("<init>()V " + Opcodes.ACC_PUBLIC, "<init>(J)V " + Opcodes.ACC_PUBLIC,
						"make()Lg/A; " + (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)),
				node.methods.stream().map(method -> method.name + method.desc + " " + method.access).toList());
		assertEquals(List.of(), node.methods.stream().filter(method -> method.instructions.size() > 0).toList());
	}

	@Test
	void aTargetTheGameDoesNotHaveFails() {
		assertThrows(IllegalStateException.class,
				() -> CompileStubs.stubs(Map.of("g/Gone.recipe", type("g/Gone", null, List.of("x"), Map.of())), Map.of(), Map.of(), Map.of()));
	}

	@Test
	void whatIsWrittenByHandIsDeclaredToo() {
		Map<String, byte[]> game = Map.of("g/A.class", type("g/A", null, List.of(), Map.of("<init>()V", Opcodes.ACC_PRIVATE)));
		ClassNode node = new ClassNode();
		Map<String, byte[]> recipes = Map.of("g/A.recipe", type("g/A", null, List.of("declared"), Map.of()));
		new ClassReader(CompileStubs.stubs(recipes, Map.of(), Map.of("g/A", List.of("declared:I", "size:I", "<init>(J)V")), game).get("g/A.class")).accept(node, 0);
		assertEquals(List.of("declared:I", "size:I"), node.fields.stream().map(field -> field.name + ":" + field.desc).toList());
		assertEquals(List.of("<init>()V " + Opcodes.ACC_PUBLIC, "<init>(J)V " + Opcodes.ACC_PUBLIC),
				node.methods.stream().map(method -> method.name + method.desc + " " + method.access).toList());
	}

	@Test
	void aNewNestedClassIsKnownToItsOuterOne() {
		Map<String, byte[]> generated = new LinkedHashMap<>();
		// javac can't name the last two, and the outer class of the third is new as a whole.
		for (String name : List.of("net/minecraft/A$New", "net/minecraft/A$ffml$1", "net/minecraft/B$New")) {
			generated.put(name + ".class", type(name, null, List.of(), Map.of()));
		}
		Map<String, byte[]> stubs = CompileStubs.stubs(Map.of(), generated, Map.of(),
				Map.of("net/minecraft/A.class", type("net/minecraft/A", null, List.of(), Map.of())));
		generated.forEach((path, data) -> assertEquals(data, stubs.get(path), path));
		assertEquals(Set.of("net/minecraft/A.class", "net/minecraft/A$New.class", "net/minecraft/A$ffml$1.class", "net/minecraft/B$New.class"),
				stubs.keySet());
		ClassNode node = new ClassNode();
		new ClassReader(stubs.get("net/minecraft/A.class")).accept(node, 0);
		assertEquals(List.of("New"), node.innerClasses.stream().map(inner -> inner.innerName).toList());
	}
}
