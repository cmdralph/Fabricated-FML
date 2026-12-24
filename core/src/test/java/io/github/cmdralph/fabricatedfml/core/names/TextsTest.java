package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class TextsTest {
	/** {@code m_2_} has several names: the descriptor or the owner has to say which. */
	private static final Names NAMES = Names.parse("""
			names 1
			c game/Side game/class_1
			c game/Living game/class_2
			m m_1_ method_1
			m m_2_ method_2
			o game/Living m_2_ (Lgame/Living;)V method_2
			b game/Living m_2_ (Lgame/Side;)V method_2
			o game/Side m_2_ (Lgame/Living;)V method_20
			o game/Side m_2_ (Lgame/Side;)V method_30
			o game/Side m_2_ (I)V method_40
			""");

	private static String renamed(String text) {
		return Texts.rename(text, NAMES, type -> List.of());
	}

	private static void check(Map<String, String> cases) {
		assertAll(cases.entrySet().stream().map(one -> (Executable) () -> assertEquals(one.getValue(), renamed(one.getKey()), one.getKey())));
	}

	@Test
	void aNameWithSeveralTargetsStaysUnlessItsDescriptorOrOwnerSaysWhich() {
		check(Map.of(
				"m_1_", "method_1",
				"m_2_", "m_2_",
				"m_2_(I)V", "method_40(I)V",
				"m_2_(Lgame/Living;)V", "m_2_(Lgame/Living;)V",
				"m_2_(J)V", "method_2(J)V",
				"Lgame/Side;m_2_(Lgame/Living;)V", "Lgame/class_1;method_20(Lgame/class_2;)V",
				"game.Living.m_2_(Lgame/Living;)V", "game.class_2.method_2(Lgame/class_2;)V",
				"game/Side.m_1_", "game/class_1.method_1",
				"Lmod/Own;m_1_:I", "Lmod/Own;method_1:I"));
	}

	@Test
	void classesAreRenamedWhereverADescriptorWritesThemInAString() {
		check(Map.of(
				"(Lgame/Side;\u0001)V", "(Lgame/class_1;\u0001)V",
				"(Lgame/Side;)\u0001", "(Lgame/class_1;)\u0001",
				"\u0001Lgame/Living;\u0001Lmod/Own;Lgame/Side;", "\u0001Lgame/class_2;\u0001Lmod/Own;Lgame/class_1;",
				"of type LLgame/Side; or Lgame/Side or Lgame/Nothing;", "of type LLgame/class_1; or Lgame/Side or Lgame/Nothing;",
				"a game.Side", "a game.Side",
				"x".repeat(2000) + "Lgame/Side;", "x".repeat(2000) + "Lgame/class_1;"));
	}

	@Test
	void aStringOfNothingButBeginningsOfNamesTakesNoTimeToRead() {
		String text = "L".repeat(60_000) + ";";
		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertEquals(text, renamed(text)));
	}

	/** What a class that uses these strings, and asks the helper where told to, gives cause to doubt. */
	private static List<String> doubted(boolean asksHelper, String... texts) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "mod/A", null, "java/lang/Object", null);
		MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "say", "()V", null, null);
		method.visitCode();
		for (String text : texts) method.visitLdcInsn(text);
		if (asksHelper) {
			method.visitMethodInsn(Opcodes.INVOKESTATIC, "net/minecraftforge/fml/util/ObfuscationReflectionHelper", "remapName", "()V", false);
		}
		method.visitMaxs(2, 1);
		method.visitEnd();
		writer.visitEnd();
		List<String> doubts = new ArrayList<>();
		new ClassReader(writer.toByteArray()).accept(new ClassRenamer(NAMES, type -> List.of()).renaming(new ClassWriter(0), doubts::add), 0);
		return doubts;
	}

	@Test
	void aStringThatStillNamesSomethingOfTheGameIsDoubted() {
		assertAll(Stream.of("m_2_", "m_2_(Lgame/Living;)V", "set m_1_ here", "game/Side.class", "m_1_(\u0001")
				.map(text -> (Executable) () -> assertEquals(1, doubted(false, text).size(), text)));
		assertEquals(List.of(), doubted(false, "m_1_", "game/Side", "(Lgame/Side;)\u0001", "lambda$m_1_$0", "items_2_", "a game.Side", "mod/Own.class"));
		// Once for a string that the class names twice.
		assertEquals(1, doubted(false, "m_2_", "m_2_").size());
	}

	/** The helper gets the name with the class and the parameters, and asks the table when the game runs. */
	@Test
	void aNameThatIsGivenToTheHelperIsNotDoubted() {
		assertEquals(List.of(), doubted(true, "m_2_"));
	}
}
