package io.github.cmdralph.fabricatedfml.core.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Attribute;
import org.objectweb.asm.ByteVector;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class ClassLimitsTest {
	private static byte[] type(Consumer<ClassWriter> body) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "a/A", null, "java/lang/Object", new String[] { "a/B", "a/C" });
		body.accept(writer);
		writer.visitEnd();
		return writer.toByteArray();
	}

	private static void method(ClassWriter writer, String name, String desc) {
		writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, desc, null, null).visitEnd();
	}

	private static byte[] constant(Object value) {
		return type(writer -> {
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_STATIC, "a", "()V", null, null);
			code.visitCode();
			code.visitLdcInsn(value);
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(1, 0);
			code.visitEnd();
		});
	}

	@Test
	void allowsTheLargestClassesOfTheJdk() throws IOException {
		for (String name : new String[] { "java/lang/Object", "java/lang/Character", "java/util/concurrent/ConcurrentHashMap", "java/lang/invoke/MethodHandles$Lookup" }) {
			assertTrue(ClassLimits.allow(ClassIndex.JDK.read(name)), name);
		}
	}

	@Test
	void limitsHowLongANameIsWhereverItIsUsed() {
		String longest = "x".repeat(8192);
		assertTrue(ClassLimits.allow(type(writer -> method(writer, longest, "()V"))));
		assertFalse(ClassLimits.allow(type(writer -> method(writer, longest + "x", "()V"))));
		assertFalse(ClassLimits.allow(type(writer -> writer.visitField(0, longest + "x", "I", null, null).visitEnd())));
		assertFalse(ClassLimits.allow(constant(Type.getObjectType(longest + "x"))));
		assertTrue(ClassLimits.allow(constant("x".repeat(60_000))), "text is no name");
	}

	@Test
	void refusesMoreArgumentsThanTheJvmTakes() {
		assertTrue(ClassLimits.allow(type(writer -> method(writer, "a", "(" + "[I".repeat(255) + ")V"))));
		assertFalse(ClassLimits.allow(type(writer -> method(writer, "a", "(" + "I".repeat(256) + ")V"))));
		assertFalse(ClassLimits.allow(constant(Type.getMethodType("(" + "La;".repeat(256) + ")V"))));
		assertTrue(ClassLimits.allow(constant(Type.getMethodType("(" + "La/long/Name;".repeat(200) + ")V"))));
	}

	/** The descriptor is in the file once and in memory once for each method. */
	@Test
	void limitsWhatTheMembersNamesTakeTogether() {
		String desc = "(" + "La/quite/long/Name;".repeat(200) + ")V";
		assertTrue(ClassLimits.allow(type(writer -> {
			for (int i = 0; i < 10; i++) method(writer, "m" + i, desc);
		})));
		assertFalse(ClassLimits.allow(type(writer -> {
			for (int i = 0; i < 5000; i++) method(writer, "m" + i, desc);
		})));
		assertFalse(ClassLimits.allow(type(writer -> {
			for (int i = 0; i < 5000; i++) writer.visitField(0, "f" + i, "L" + "x".repeat(4000) + ";", null, null).visitEnd();
		})));
	}

	@Test
	void refusesLengthsThatAreNotTrue() {
		assertFalse(ClassLimits.allow(TestJars.classWithAnOversizedAttribute("a/A")));
		byte[] code = constant("text");
		int found = 0;
		// The method's code is three bytes: ldc with its constant, and return, after stack 1, locals 0 and its length.
		for (int at = 0; at < code.length - 8; at++) {
			if (code[at] != 0 || code[at + 1] != 1 || code[at + 2] != 0 || code[at + 3] != 0 || code[at + 7] != 3) continue;
			byte[] claiming = code.clone();
			claiming[at + 4] = 0x7F;
			assertFalse(ClassLimits.allow(claiming));
			found++;
		}
		assertTrue(ClassLimits.allow(code));
		assertEquals(1, found);
	}

	/** The JVM only knows it on a method; anywhere else it is passed over like any name it doesn't know. */
	@Test
	void anAttributeThatIsOnlyCalledCodeIsNoCode() {
		Attribute named = new Attribute("Code") {
			@Override
			protected ByteVector write(ClassWriter writer, byte[] code, int length, int maxStack, int maxLocals) {
				return new ByteVector().putInt(-1).putInt(-1).putInt(-1);
			}
		};
		assertTrue(ClassLimits.allow(type(writer -> writer.visitAttribute(named))));
		assertTrue(ClassLimits.allow(type(writer -> writer.visitField(Opcodes.ACC_PUBLIC, "a", "I", null, null).visitAttribute(named))));
		assertTrue(ClassLimits.allow(type(writer -> {
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_STATIC, "a", "()V", null, null);
			code.visitCode();
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(0, 0);
			code.visitAttribute(new Attribute("Code") {
				@Override
				public boolean isCodeAttribute() {
					return true;
				}

				@Override
				protected ByteVector write(ClassWriter writer, byte[] bytes, int length, int maxStack, int maxLocals) {
					return new ByteVector().putInt(-1).putInt(-1).putInt(-1);
				}
			});
			code.visitEnd();
		})));
	}

	@Test
	void whatIsNoClassNeverThrows() {
		byte[] fine = type(writer -> method(writer, "a", "()V"));
		assertTrue(ClassLimits.allow(fine));
		for (int length = 0; length < fine.length; length++) ClassLimits.allow(Arrays.copyOf(fine, length));
		for (int at = 0; at < fine.length; at++) {
			byte[] broken = fine.clone();
			broken[at] = (byte) 0xFF;
			ClassLimits.allow(broken);
		}
		assertFalse(ClassLimits.allow(new byte[0]));
	}

	@Test
	void whatItRefusesIsNotThere() {
		ClassBytesSource source = name -> name.equals("a/A") ? type(writer -> method(writer, "x".repeat(9000), "()V")) : null;
		assertEquals(null, source.readNode("a/A", 0));
		assertEquals(null, new ClassIndex(source).get("a/A"));
	}

	/** The game loads it all the same. */
	@Test
	void ofAClassTooLargeToParseOnlyItsPlaceIsKnown() {
		byte[] large = type(writer -> {
			method(writer, "run", "()V");
			writer.visitAttribute(new Attribute("Padding") {
				@Override
				protected ByteVector write(ClassWriter to, byte[] code, int length, int stack, int locals) {
					return new ByteVector().putByteArray(new byte[ClassBytesSource.MAX_PARSED], 0, ClassBytesSource.MAX_PARSED);
				}
			});
		});
		assertTrue(ClassLimits.allow(large));
		assertEquals(null, ((ClassBytesSource) name -> large).readNode("a/A", 0));
		ClassIndex.ClassInfo info = new ClassIndex(name -> name.equals("a/A") ? large : null).get("a/A");
		assertTrue(info.isPartial());
		assertEquals("java/lang/Object", info.superName());
		assertEquals(Map.of(), info.methods());
		assertEquals(0, ClassIndex.sizeOfMembers(large));
		assertEquals("run()V".length() + 100, ClassIndex.sizeOfMembers(type(writer -> method(writer, "run", "()V"))));
	}
}
