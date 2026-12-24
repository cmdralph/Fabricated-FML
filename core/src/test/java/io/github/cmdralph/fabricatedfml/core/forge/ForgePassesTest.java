package io.github.cmdralph.fabricatedfml.core.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

class ForgePassesTest {
	private static final ForgePasses PASSES = new ForgePasses(Side.SERVER, name -> List.of());

	private static byte[] plain() {
		ClassWriter writer = Classes.type("mod/Plain", "java/lang/Object");
		Classes.constructor(writer, "java/lang/Object");
		return writer.toByteArray();
	}

	@Test
	void aClassThatForgeLeavesAloneIsTheSameArray() throws Exception {
		byte[] data = plain();
		assertSame(data, PASSES.apply(data));
		assertFalse(PASSES.apply(Classes.node(data)));
	}

	@Test
	void aClassThatCannotBeReadIsRefused() {
		byte[] data = plain();
		assertThrows(RefusedClassException.class, () -> PASSES.apply(Arrays.copyOf(data, data.length / 2)));
		assertThrows(RefusedClassException.class, () -> PASSES.apply(new byte[] {1, 2, 3}));
		assertThrows(RefusedClassException.class, () -> PASSES.apply(Arrays.copyOf(data, 2 << 20)));
	}

	@Test
	void aPrivateListenerIsRefusedEvenWhereItsMethodWouldBeTakenOut() {
		ClassWriter writer = Classes.type("mod/Both", "java/lang/Object");
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "on", "()V", null, null);
		Classes.mark(method, "net/minecraftforge/eventbus/api/SubscribeEvent");
		AnnotationVisitor onlyIn = method.visitAnnotation("Lnet/minecraftforge/api/distmarker/OnlyIn;", true);
		onlyIn.visitEnum("value", "Lnet/minecraftforge/api/distmarker/Dist;", "CLIENT");
		onlyIn.visitEnd();
		method.visitCode();
		method.visitInsn(Opcodes.RETURN);
		method.visitMaxs(0, 0);
		RefusedClassException refused = assertThrows(RefusedClassException.class, () -> PASSES.apply(writer.toByteArray()));
		assertEquals("Illegal private member with @SubscribeEvent annotation: mod.Both.on", refused.getMessage());
	}

	/** What a jar was made into depends on the classes above its own, the missing ones too. */
	@Test
	void theClassesWhoseSuperclassesWereAskedForAreTold() throws Exception {
		ForgePasses passes = new ForgePasses(Side.SERVER, name -> name.equals("lib/Base") ? List.of("lib/Gone") : List.of());
		assertEquals(Set.of(), passes.asked());
		ClassWriter writer = Classes.type("mod/Listener", "lib/Base");
		Classes.constructor(writer, "lib/Base");
		byte[] data = writer.toByteArray();
		assertSame(data, passes.apply(data));
		assertEquals(List.of("lib/Base", "lib/Gone"), List.copyOf(passes.asked()));
	}

	@Test
	void aParsedClassIsChangedWhereItStands() throws Exception {
		ClassWriter writer = Classes.type("mod/Held", "java/lang/Object");
		writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "IT", "Ljava/lang/Object;", null, null)
				.visitAnnotation("Lnet/minecraftforge/registries/ObjectHolder;", true).visitEnd();
		ClassNode node = Classes.node(writer.toByteArray());
		assertTrue(PASSES.apply(node));
		assertEquals(0, node.fields.get(0).access & Opcodes.ACC_FINAL);
	}
}
