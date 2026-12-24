package io.github.cmdralph.fabricatedfml.core.forge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

class ObjectHoldersTest {
	private static final ForgePasses PASSES = new ForgePasses(Side.CLIENT, name -> List.of());
	private static final int CONSTANT = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL;

	private static void field(ClassWriter writer, int access, String name, String descriptor, boolean isHeld) {
		var field = writer.visitField(access, name, descriptor, null, null);
		if (isHeld) field.visitAnnotation("Lnet/minecraftforge/registries/ObjectHolder;", true).visitEnd();
		field.visitEnd();
	}

	private static byte[] holders(String name) {
		ClassWriter writer = Classes.type(name, "java/lang/Object");
		field(writer, CONSTANT, "HELD", "Ljava/lang/Object;", true);
		field(writer, CONSTANT, "PLAIN", "Ljava/lang/Object;", false);
		field(writer, CONSTANT, "NUMBER", "I", true);
		field(writer, CONSTANT, "MANY", "[Ljava/lang/Object;", true);
		field(writer, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "HIDDEN", "Ljava/lang/Object;", true);
		return writer.toByteArray();
	}

	@Test
	void markedPublicConstantsLoseFinal() throws Exception {
		Classes classes = new Classes();
		classes.add(PASSES.apply(holders("mod/Holders")));
		Class<?> type = classes.get("mod/Holders");
		Field held = type.getField("HELD");
		assertFalse(Modifier.isFinal(held.getModifiers()));
		assertTrue(held.isSynthetic());
		held.set(null, "filled");
		for (String other : List.of("PLAIN", "NUMBER", "MANY", "HIDDEN")) {
			assertTrue(Modifier.isFinal(type.getDeclaredField(other).getModifiers()), other);
		}
	}

	@Test
	void theGameAndMostOfForgeKeepTheirs() throws Exception {
		for (String name : List.of("net/minecraft/Holders", "com/mojang/Holders", "net/minecraftforge/common/Holders")) {
			byte[] data = holders(name);
			assertSame(data, PASSES.apply(data));
		}
		byte[] debug = holders("net/minecraftforge/debug/Holders");
		assertFalse(debug == PASSES.apply(debug));
	}
}
