package io.github.cmdralph.fabricatedfml.core.forge;

import static io.github.cmdralph.fabricatedfml.core.forge.Classes.node;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

class DistCleanerTest {
	private static final String ONLY_IN = "Lnet/minecraftforge/api/distmarker/OnlyIn;";
	private static final String DIST = "Lnet/minecraftforge/api/distmarker/Dist;";
	private static final ForgePasses CLIENT = new ForgePasses(Side.CLIENT, name -> List.of());
	private static final ForgePasses SERVER = new ForgePasses(Side.SERVER, name -> List.of());
	private static final Handle LAMBDAS = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
			"(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
					+ "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",
			false);

	private static void onlyIn(AnnotationVisitor annotation, String side) {
		annotation.visitEnum("value", DIST, side);
		annotation.visitEnd();
	}

	/** A method that returns a supplier made of the named synthetic method, which returns {@code answer}. */
	private static void supplier(ClassWriter writer, String name, String body, String side) {
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, "()Ljava/util/function/Supplier;", null, null);
		if (side != null) onlyIn(method.visitAnnotation(ONLY_IN, true), side);
		method.visitCode();
		method.visitInvokeDynamicInsn("get", "()Ljava/util/function/Supplier;", LAMBDAS, Type.getType("()Ljava/lang/Object;"),
				new Handle(Opcodes.H_INVOKESTATIC, "mod/Sides", body, "()Ljava/lang/Object;", false), Type.getType("()Ljava/lang/Object;"));
		method.visitInsn(Opcodes.ARETURN);
		method.visitMaxs(0, 0);
	}

	private static void synthetic(ClassWriter writer, String name, String inner) {
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, name, "()Ljava/lang/Object;", null, null);
		method.visitCode();
		if (inner == null) {
			method.visitLdcInsn(name);
		} else {
			method.visitMethodInsn(Opcodes.INVOKESTATIC, "mod/Sides", inner, "()Ljava/util/function/Supplier;", false);
		}
		method.visitInsn(Opcodes.ARETURN);
		method.visitMaxs(0, 0);
	}

	private static byte[] sides() {
		ClassWriter writer = Classes.type("mod/Sides", "java/lang/Object");
		onlyIn(writer.visitField(Opcodes.ACC_PUBLIC, "screen", "Ljava/lang/Object;", null, null).visitAnnotation(ONLY_IN, true), "CLIENT");
		writer.visitField(Opcodes.ACC_PUBLIC, "kept", "Ljava/lang/Object;", null, null);
		supplier(writer, "draw", "lambda$draw$0", "CLIENT");
		// The lambda of the method that goes holds another lambda.
		MethodVisitor outer = writer.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, "lambda$draw$0",
				"()Ljava/lang/Object;", null, null);
		outer.visitCode();
		outer.visitInvokeDynamicInsn("get", "()Ljava/util/function/Supplier;", LAMBDAS, Type.getType("()Ljava/lang/Object;"),
				new Handle(Opcodes.H_INVOKESTATIC, "mod/Sides", "lambda$draw$1", "()Ljava/lang/Object;", false), Type.getType("()Ljava/lang/Object;"));
		outer.visitInsn(Opcodes.ARETURN);
		outer.visitMaxs(0, 0);
		synthetic(writer, "lambda$draw$1", null);
		supplier(writer, "tick", "lambda$tick$0", null);
		synthetic(writer, "lambda$tick$0", null);
		return writer.toByteArray();
	}

	@Test
	void membersOfTheOtherSideGoWithTheirLambdas() throws Exception {
		Classes classes = new Classes();
		byte[] changed = SERVER.apply(sides());
		ClassNode node = node(changed);
		assertEquals(List.of("kept"), node.fields.stream().map(field -> field.name).toList());
		assertEquals(List.of("tick", "lambda$tick$0"), node.methods.stream().map(method -> method.name).toList());
		classes.add(changed);
		Supplier<?> tick = (Supplier<?>) classes.get("mod/Sides").getMethod("tick").invoke(null);
		assertEquals("lambda$tick$0", tick.get());

		byte[] data = sides();
		assertSame(data, CLIENT.apply(data));
	}

	@Test
	void aMarkedInterfaceIsNoLongerImplemented() throws Exception {
		ClassWriter writer = Classes.type("mod/Screen", "java/lang/Object", "java/lang/Runnable", "client/Only");
		AnnotationVisitor many = writer.visitAnnotation("Lnet/minecraftforge/api/distmarker/OnlyIns;", true);
		AnnotationVisitor list = many.visitArray("value");
		AnnotationVisitor one = list.visitAnnotation(null, ONLY_IN);
		one.visit("_interface", Type.getObjectType("client/Only"));
		onlyIn(one, "CLIENT");
		list.visitEnd();
		many.visitEnd();
		byte[] data = writer.toByteArray();

		ClassNode server = node(SERVER.apply(data));
		assertEquals(List.of("java/lang/Runnable"), server.interfaces);
		assertNull(server.visibleAnnotations == null || server.visibleAnnotations.isEmpty() ? null : server.visibleAnnotations);
		// The mark goes on this side too, though the interface stays.
		byte[] client = CLIENT.apply(data);
		assertNotSame(data, client);
		assertEquals(List.of("java/lang/Runnable", "client/Only"), node(client).interfaces);
	}

	@Test
	void aClassOfTheOtherSideIsNotDefined() throws Exception {
		ClassWriter writer = Classes.type("mod/Screen", "java/lang/Object");
		onlyIn(writer.visitAnnotation(ONLY_IN, true), "CLIENT");
		byte[] data = writer.toByteArray();
		WrongSideException refused = assertThrows(WrongSideException.class, () -> SERVER.apply(data));
		assertEquals("Attempted to load class mod/Screen for invalid dist DEDICATED_SERVER", refused.getMessage());
		assertNotSame(data, CLIENT.apply(data));
	}

	private static byte[] marked(String name, String side) {
		ClassWriter writer = Classes.type(name, "java/lang/Object");
		onlyIn(writer.visitField(Opcodes.ACC_PUBLIC, "screen", "I", null, null).visitAnnotation(ONLY_IN, true), side);
		return writer.toByteArray();
	}

	@Test
	void forgesClassesAndOnAClientTheGamesAreNotLookedAt() throws Exception {
		for (String name : List.of("net/minecraftforge/Thing", "net/minecraft/Thing", "com/mojang/Thing")) {
			byte[] servers = marked(name, "DEDICATED_SERVER");
			assertSame(servers, CLIENT.apply(servers));
		}
		byte[] forges = marked("net/minecraftforge/Thing", "CLIENT");
		assertSame(forges, SERVER.apply(forges));
		// The game's own classes are cleaned on a server.
		assertEquals(List.of(), node(SERVER.apply(marked("net/minecraft/Thing", "CLIENT"))).fields);
	}

	@Test
	void aMarkThatNamesNoSideIsRefused() {
		ClassWriter writer = Classes.type("mod/Broken", "java/lang/Object");
		writer.visitField(Opcodes.ACC_PUBLIC, "screen", "I", null, null).visitAnnotation(ONLY_IN, true).visitEnd();
		byte[] data = writer.toByteArray();
		assertThrows(RefusedClassException.class, () -> SERVER.apply(data));
	}
}
