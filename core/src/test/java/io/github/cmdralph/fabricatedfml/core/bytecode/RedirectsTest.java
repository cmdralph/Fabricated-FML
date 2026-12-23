package io.github.cmdralph.fabricatedfml.core.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

class RedirectsTest {
	@Test
	void aClassThatCantOrNeedNotBeRewrittenStaysAsItIs() {
		Redirects.Targets all = (owner, name, descriptor) -> "ours/Type." + name;
		Redirects.Targets none = (owner, name, descriptor) -> null;
		byte[] plain = TestJars.emptyClass("a/Plain", "java/lang/Object");
		assertSame(plain, Redirects.applyIfSafe(plain, none));
		// The only call is the constructor's own, which is left whatever the rules say.
		assertSame(plain, Redirects.applyIfSafe(plain, all));
		byte[] broken = { 1, 2, 3 };
		assertSame(broken, Redirects.applyIfSafe(broken, all));
		byte[] oversized = TestJars.classWithAnOversizedAttribute("a/Big");
		assertSame(oversized, Redirects.applyIfSafe(oversized, all));
		byte[] huge = new byte[ClassBytesSource.MAX_PARSED + 1];
		assertSame(huge, Redirects.applyIfSafe(huge, all));
	}

	/** What takes the place of a question leaves the code around it as it was, so that the class still runs. */
	@Test
	void aQuestionForATypeGoesToTheMethodThatAnswersIt() throws ReflectiveOperationException {
		String answers = Answers.class.getName().replace('.', '/');
		byte[] asks = asking("java/lang/Number");
		Redirects.Targets number = new Redirects.Targets() {
			@Override
			public String of(String owner, String name, String descriptor) {
				return null;
			}

			@Override
			public String ofCheck(String type) {
				return type.equals("java/lang/Number") ? answers + ".isText" : null;
			}
		};
		assertEquals("no", answer(asks, "text"));
		assertEquals("yes", answer(Redirects.applyIfSafe(asks, number), "text"));
		assertEquals("no", answer(Redirects.applyIfSafe(asks, number), 1));
		byte[] other = asking("java/lang/Boolean");
		assertSame(other, Redirects.applyIfSafe(other, number));
	}

	public static final class Answers {
		public static boolean isText(Object asked) {
			return asked instanceof String;
		}
	}

	private static byte[] asking(String type) {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "a/Asks", null, "java/lang/Object", null);
		MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "ask", "(Ljava/lang/Object;)Ljava/lang/String;", null, null);
		Label no = new Label();
		code.visitCode();
		code.visitVarInsn(Opcodes.ALOAD, 0);
		code.visitTypeInsn(Opcodes.INSTANCEOF, type);
		code.visitJumpInsn(Opcodes.IFEQ, no);
		code.visitLdcInsn("yes");
		code.visitInsn(Opcodes.ARETURN);
		code.visitLabel(no);
		code.visitLdcInsn("no");
		code.visitInsn(Opcodes.ARETURN);
		code.visitMaxs(0, 0);
		code.visitEnd();
		writer.visitEnd();
		return writer.toByteArray();
	}

	private static Object answer(byte[] type, Object asked) throws ReflectiveOperationException {
		return new ClassLoader(RedirectsTest.class.getClassLoader()) {
			Class<?> define() {
				return defineClass("a.Asks", type, 0, type.length);
			}
		}.define().getMethod("ask", Object.class).invoke(null, asked);
	}
}
