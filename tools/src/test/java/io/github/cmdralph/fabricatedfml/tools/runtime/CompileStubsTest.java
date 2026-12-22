package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.AddedConstructors;

class CompileStubsTest {
	/** @param target what the class is a mixin of, or null */
	static byte[] type(String name, String target, List<String> fields, Map<String, Integer> methods) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
		if (target != null) {
			var annotation = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
			var list = annotation.visitArray("value");
			list.visit(null, Type.getObjectType(target));
			list.visitEnd();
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
	void theGamesClassGetsWhatIsAdded() {
		Map<String, byte[]> game = Map.of("g/A.class", type("g/A", null, List.of("old"), Map.of("<init>()V", Opcodes.ACC_PUBLIC)),
				"g/B.class", type("g/B", null, List.of(), Map.of()));
		Map<String, byte[]> generated = Map.of(
				"m/A.class", type("m/A", "g/A", List.of("old", "added"), Map.of("<init>(Z)V", Opcodes.ACC_PUBLIC,
						"make()Lm/A;", Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, "lambda$make$0()V", Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC)),
				AddedConstructors.carrier("g/A") + ".class", type(AddedConstructors.carrier("g/A"), null, List.of(), Map.of("<init>(J)V", Opcodes.ACC_PROTECTED)));
		Map<String, byte[]> stubs = CompileStubs.stubs(generated, Map.of(), game);
		assertEquals(Set.of("g/A.class"), stubs.keySet());
		ClassNode node = new ClassNode();
		new ClassReader(stubs.get("g/A.class")).accept(node, 0);
		assertEquals(List.of("old", "added"), node.fields.stream().map(field -> field.name).toList());
		assertEquals(List.of("<init>()V " + Opcodes.ACC_PUBLIC, "make()Lg/A; " + (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC), "<init>(J)V " + Opcodes.ACC_PUBLIC),
				node.methods.stream().map(method -> method.name + method.desc + " " + method.access).toList());
		assertEquals(List.of(), node.methods.stream().filter(method -> method.instructions.size() > 0).toList());
	}

	@Test
	void aTargetTheGameDoesNotHaveFails() {
		assertThrows(IllegalStateException.class, () -> CompileStubs.stubs(Map.of("m/A.class", type("m/A", "g/Gone", List.of("x"), Map.of())), Map.of(), Map.of()));
	}

	@Test
	void whatIsWrittenByHandIsDeclaredToo() {
		Map<String, byte[]> game = Map.of("g/A.class", type("g/A", null, List.of(), Map.of("<init>()V", Opcodes.ACC_PRIVATE)));
		ClassNode node = new ClassNode();
		new ClassReader(CompileStubs.stubs(Map.of(), Map.of("g/A", List.of("size:I", "<init>(J)V")), game).get("g/A.class")).accept(node, 0);
		assertEquals(List.of("size:I"), node.fields.stream().map(field -> field.name + ":" + field.desc).toList());
		assertEquals(List.of("<init>()V " + Opcodes.ACC_PUBLIC, "<init>(J)V " + Opcodes.ACC_PUBLIC),
				node.methods.stream().map(method -> method.name + method.desc + " " + method.access).toList());
	}

	@Test
	void aNewNestedClassIsKnownToItsOuterOne() {
		byte[] nested = type("net/minecraft/A$New", null, List.of(), Map.of());
		Map<String, byte[]> stubs = CompileStubs.stubs(Map.of("net/minecraft/A$New.class", nested), Map.of(),
				Map.of("net/minecraft/A.class", type("net/minecraft/A", null, List.of(), Map.of())));
		assertEquals(nested, stubs.get("net/minecraft/A$New.class"));
		ClassNode node = new ClassNode();
		new ClassReader(stubs.get("net/minecraft/A.class")).accept(node, 0);
		assertEquals("New", node.innerClasses.get(0).innerName);
	}
}
