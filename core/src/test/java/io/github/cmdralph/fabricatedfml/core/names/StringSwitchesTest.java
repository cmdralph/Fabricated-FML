package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Switches over strings as javac compiles them, renamed and then run: a case has to match its new string. */
class StringSwitchesTest {
	/** {@code a} is a class of the game, so that a switch of single letters, which javac makes a table of, has one. */
	private static final Names NAMES = Names.parse("""
			names 1
			c game/Side game/class_1
			c a z
			m m_1_ method_1
			""");

	@TempDir
	Path folder;

	private final List<String> doubts = new ArrayList<>();

	/** The class {@code Switches} with the method {@code int of(String)} of this body, renamed and loaded. */
	private Class<?> renamed(String body) throws IOException, ClassNotFoundException {
		SimpleJavaFileObject source = new SimpleJavaFileObject(URI.create("string:///Switches.java"), SimpleJavaFileObject.Kind.SOURCE) {
			@Override
			public CharSequence getCharContent(boolean ignoreEncodingErrors) {
				return "public class Switches { public static int of(String s) { " + body + " } }";
			}
		};
		assertEquals(true, ToolProvider.getSystemJavaCompiler()
				.getTask(null, null, null, List.of("-d", folder.toString(), "--release", "17"), null, List.of(source)).call());
		return loaded(Files.readAllBytes(folder.resolve("Switches.class")));
	}

	private Class<?> loaded(byte[] data) throws ClassNotFoundException {
		ClassWriter writer = new ClassWriter(0);
		new ClassReader(data).accept(new ClassRenamer(NAMES, type -> List.of()).renaming(writer, doubts::add), 0);
		byte[] renamed = writer.toByteArray();
		return new ClassLoader(getClass().getClassLoader()) {
			@Override
			protected Class<?> findClass(String name) {
				return defineClass(name, renamed, 0, renamed.length);
			}
		}.loadClass("Switches");
	}

	private static List<Object> of(Class<?> type, String... texts) throws ReflectiveOperationException {
		List<Object> found = new ArrayList<>();
		for (String text : texts) found.add(type.getMethod("of", String.class).invoke(null, text));
		return found;
	}

	@Test
	void aCaseThatIsRenamedMatchesItsNewString() throws Exception {
		Class<?> type = renamed("""
				switch (s) {
					case "m_1_": return 1;
					case "game.Side": return 2;
					case "plain": return 3;
					case "Aa": return 4;
					case "BB": return 5;
					default: return 0;
				}""");
		assertEquals(List.of(1, 2, 3, 4, 5, 0, 0), of(type, "method_1", "game.class_1", "plain", "Aa", "BB", "m_1_", "game.Side"));
		assertEquals(List.of(), doubts);
	}

	@Test
	void aSwitchThatIsATableIsRekeyedToo() throws Exception {
		Class<?> type = renamed("switch (s) { case \"a\": return 1; case \"b\": return 2; case \"c\": return 3; default: return 0; }");
		assertEquals(List.of(1, 2, 3, 0), of(type, "z", "b", "c", "a"));
		assertEquals(List.of(), doubts);
	}

	@Test
	void twoCasesThatBecomeOneStringAreDoubted() throws Exception {
		renamed("switch (s) { case \"game.Side\": return 1; case \"game.class_1\": return 2; default: return 0; }");
		assertEquals(1, doubts.size(), doubts.toString());
	}

	/** A switch over hashes whose case compares in a way that no compiler writes: nothing says which strings lead there. */
	@Test
	void aSwitchOfAnotherShapeIsDoubtedWhereStringsAreRenamed() throws Exception {
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "Switches", null, "java/lang/Object", null);
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "of", "(Ljava/lang/String;)I", null, null);
		Label found = new Label();
		Label otherwise = new Label();
		method.visitCode();
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "hashCode", "()I", false);
		method.visitLookupSwitchInsn(otherwise, new int[] {"m_1_".hashCode()}, new Label[] {found});
		method.visitLabel(found);
		method.visitLdcInsn("m_1_");
		method.visitVarInsn(Opcodes.ALOAD, 0);
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "contentEquals", "(Ljava/lang/CharSequence;)Z", false);
		method.visitInsn(Opcodes.IRETURN);
		method.visitLabel(otherwise);
		method.visitInsn(Opcodes.ICONST_0);
		method.visitInsn(Opcodes.IRETURN);
		method.visitMaxs(0, 0);
		method.visitEnd();
		writer.visitEnd();
		assertEquals(List.of(0), of(loaded(writer.toByteArray()), "other"));
		assertEquals(1, doubts.size(), doubts.toString());
	}
}
