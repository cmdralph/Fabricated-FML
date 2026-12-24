package io.github.cmdralph.fabricatedfml.core.forge;

import static io.github.cmdralph.fabricatedfml.core.forge.Classes.node;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

class EnumFactoriesTest {
	private static final ForgePasses PASSES = new ForgePasses(Side.SERVER, name -> List.of());
	private static final String NAME = "mod/Tool";
	private static final String SELF = "Lmod/Tool;";
	private static final String ARRAY = "[Lmod/Tool;";
	/** One argument of each kind that a frame tells apart. */
	private static final String ARGUMENTS = "IJFDZ[Ljava/lang/String;";
	private static final String CONSTRUCTOR = "(Ljava/lang/String;I" + ARGUMENTS + ")V";
	private static final String FACTORY = "(Ljava/lang/String;" + ARGUMENTS + ")" + SELF;
	private static final int ENUM = Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER | Opcodes.ACC_ENUM;
	private static final int VALUES = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC;

	/** An enum of one constant, as a compiler writes it, whose {@code create} only throws. */
	private static byte[] tools(String factory, boolean hasValues, boolean isMarked) {
		ClassWriter writer = Classes.type(ENUM, NAME, null, "java/lang/Enum", isMarked ? new String[] {Classes.EXTENSIBLE} : new String[0]);
		writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM, "PICK", SELF, null, null);
		writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "INITS", "I", null, null);
		writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "weight", "J", null, null);
		writer.visitField(hasValues ? VALUES : Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "$VALUES", ARRAY, null, null);

		MethodVisitor code = writer.visitMethod(Opcodes.ACC_PRIVATE, "<init>", CONSTRUCTOR, null, null);
		code.visitCode();
		code.visitVarInsn(Opcodes.ALOAD, 0);
		code.visitVarInsn(Opcodes.ALOAD, 1);
		code.visitVarInsn(Opcodes.ILOAD, 2);
		code.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Enum", "<init>", "(Ljava/lang/String;I)V", false);
		code.visitVarInsn(Opcodes.ALOAD, 0);
		code.visitVarInsn(Opcodes.LLOAD, 4);
		code.visitFieldInsn(Opcodes.PUTFIELD, NAME, "weight", "J");
		code.visitInsn(Opcodes.RETURN);
		code.visitMaxs(0, 0);

		code = writer.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
		code.visitCode();
		code.visitTypeInsn(Opcodes.NEW, NAME);
		code.visitInsn(Opcodes.DUP);
		code.visitLdcInsn("PICK");
		code.visitInsn(Opcodes.ICONST_0);
		code.visitInsn(Opcodes.ICONST_1);
		code.visitInsn(Opcodes.LCONST_1);
		code.visitInsn(Opcodes.FCONST_0);
		code.visitInsn(Opcodes.DCONST_0);
		code.visitInsn(Opcodes.ICONST_0);
		code.visitInsn(Opcodes.ACONST_NULL);
		code.visitMethodInsn(Opcodes.INVOKESPECIAL, NAME, "<init>", CONSTRUCTOR, false);
		code.visitFieldInsn(Opcodes.PUTSTATIC, NAME, "PICK", SELF);
		code.visitInsn(Opcodes.ICONST_1);
		code.visitTypeInsn(Opcodes.ANEWARRAY, NAME);
		code.visitInsn(Opcodes.DUP);
		code.visitInsn(Opcodes.ICONST_0);
		code.visitFieldInsn(Opcodes.GETSTATIC, NAME, "PICK", SELF);
		code.visitInsn(Opcodes.AASTORE);
		code.visitFieldInsn(Opcodes.PUTSTATIC, NAME, "$VALUES", ARRAY);
		code.visitInsn(Opcodes.RETURN);
		code.visitMaxs(0, 0);

		code = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "values", "()" + ARRAY, null, null);
		code.visitCode();
		code.visitFieldInsn(Opcodes.GETSTATIC, NAME, "$VALUES", ARRAY);
		code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ARRAY, "clone", "()Ljava/lang/Object;", false);
		code.visitTypeInsn(Opcodes.CHECKCAST, ARRAY);
		code.visitInsn(Opcodes.ARETURN);
		code.visitMaxs(0, 0);

		if (isMarked) {
			code = writer.visitMethod(Opcodes.ACC_PUBLIC, "init", "()V", null, null);
			code.visitCode();
			code.visitFieldInsn(Opcodes.GETSTATIC, NAME, "INITS", "I");
			code.visitInsn(Opcodes.ICONST_1);
			code.visitInsn(Opcodes.IADD);
			code.visitFieldInsn(Opcodes.PUTSTATIC, NAME, "INITS", "I");
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(0, 0);
		}
		if (factory != null) {
			code = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "create", factory, null, null);
			code.visitCode();
			code.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalStateException");
			code.visitInsn(Opcodes.DUP);
			code.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "()V", false);
			code.visitInsn(Opcodes.ATHROW);
			code.visitMaxs(0, 0);
		}
		return writer.toByteArray();
	}

	@Test
	void createAddsAConstantAndFindsItAgain() throws Exception {
		Classes classes = new Classes();
		classes.add(PASSES.apply(tools(FACTORY, true, true)));
		Class<?> type = classes.get(NAME);
		Method create = type.getMethod("create", String.class, int.class, long.class, float.class, double.class, boolean.class, String[].class);
		assertTrue(Modifier.isSynchronized(create.getModifiers()));
		assertTrue(!Modifier.isFinal(type.getDeclaredField("$VALUES").getModifiers()));

		Enum<?> axe = (Enum<?>) create.invoke(null, "AXE", 2, 7L, 1F, 2D, true, new String[] {"sharp"});
		assertEquals("AXE", axe.name());
		assertEquals(1, axe.ordinal());
		assertEquals(7L, type.getField("weight").get(axe));
		assertArrayEquals(new Object[] {type.getField("PICK").get(null), axe}, (Object[]) type.getMethod("values").invoke(null));
		assertEquals(1, type.getField("INITS").get(null));
		assertEquals(List.of(type), classes.get("net/minecraftforge/fml/unsafe/UnsafeHacks").getField("CLEANED").get(null));

		assertSame(axe, create.invoke(null, "axe", 9, 9L, 9F, 9D, false, null));
		assertSame(type.getField("PICK").get(null), create.invoke(null, "pick", 9, 9L, 9F, 9D, false, null));
		assertEquals(1, type.getField("INITS").get(null));
	}

	private static String refusal(byte[] data) {
		return assertThrows(RefusedClassException.class, () -> PASSES.apply(data)).getMessage();
	}

	@Test
	void enumsThatForgeRefusesAreRefusedWithItsReason() {
		String where = " (enum mod.Tool)";
		assertEquals("IExtensibleEnum has no candidate factory methods: mod.Tool", refusal(tools(null, true, true)));
		assertEquals("Enum has create method without String as first parameter: create(I)" + SELF + where,
				refusal(tools("(I)" + SELF, true, true)));
		assertEquals("Enum has create method without String as first parameter: create()" + SELF + where, refusal(tools("()" + SELF, true, true)));
		assertEquals("Enum has create method with incorrect return type: create(Ljava/lang/String;)V" + where,
				refusal(tools("(Ljava/lang/String;)V", true, true)));
		assertEquals("Enum has create method with no matching constructor: (Ljava/lang/String;I)V" + where,
				refusal(tools("(Ljava/lang/String;)" + SELF, true, true)));
		assertEquals("Enum has create method but we could not find $VALUES" + where, refusal(tools(FACTORY, false, true)));
	}

	@Test
	void anEnumWithoutTheInterfaceAndAGameLibrarysAreLeft() throws Exception {
		byte[] data = tools(FACTORY, true, false);
		assertSame(data, PASSES.apply(data));
		ClassWriter writer = Classes.type(ENUM, "com/mojang/Tool", null, "java/lang/Enum", Classes.EXTENSIBLE);
		writer.visitMethod(Opcodes.ACC_STATIC, "create", Type.getMethodDescriptor(Type.VOID_TYPE), null, null);
		byte[] library = writer.toByteArray();
		assertSame(library, PASSES.apply(library));
	}
}
