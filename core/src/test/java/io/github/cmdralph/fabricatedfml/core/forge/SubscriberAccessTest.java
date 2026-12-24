package io.github.cmdralph.fabricatedfml.core.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Modifier;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class SubscriberAccessTest {
	private static final ForgePasses PASSES = new ForgePasses(Side.CLIENT, name -> List.of());

	/** A package-private class with one static listener of the given access, and one method that is none. */
	private static byte[] listener(String name, int access) {
		ClassWriter writer = Classes.type(Opcodes.ACC_SUPER, name, null, "java/lang/Object");
		for (String method : new String[] {"on", "other"}) {
			MethodVisitor code = writer.visitMethod(access | Opcodes.ACC_STATIC, method, "()V", null, null);
			if (method.equals("on")) Classes.mark(code, "net/minecraftforge/eventbus/api/SubscribeEvent");
			code.visitCode();
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(0, 0);
		}
		return writer.toByteArray();
	}

	@Test
	void listenerMethodsAndTheirClassBecomePublic() throws Exception {
		for (int access : new int[] {0, Opcodes.ACC_PROTECTED}) {
			Classes classes = new Classes();
			classes.add(PASSES.apply(listener("mod/Listener", access)));
			Class<?> type = classes.get("mod/Listener");
			assertEquals(true, Modifier.isPublic(type.getModifiers()));
			assertEquals("on", type.getMethod("on").getName());
			assertThrows(NoSuchMethodException.class, () -> type.getMethod("other"));
			type.getMethod("on").invoke(null);
		}
	}

	@Test
	void aPrivateListenerIsRefused() {
		byte[] data = listener("mod/Listener", Opcodes.ACC_PRIVATE);
		RefusedClassException refused = assertThrows(RefusedClassException.class, () -> PASSES.apply(data));
		assertEquals("Illegal private member with @SubscribeEvent annotation: mod.Listener.on", refused.getMessage());
	}

	@Test
	void whatEventBusDoesNotLookAtIsLeft() throws Exception {
		for (String name : List.of("net/minecraft/Listener", "com/mojang/Listener", "Listener")) {
			byte[] data = listener(name, Opcodes.ACC_PRIVATE);
			assertSame(data, PASSES.apply(data));
		}
	}
}
