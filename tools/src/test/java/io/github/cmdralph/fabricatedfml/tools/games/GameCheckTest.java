package io.github.cmdralph.fabricatedfml.tools.games;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.names.Names;

/** What the check of the games lets through and what it stops. */
class GameCheckTest {
	/** A class with a method that returns {@code value} and a field of the given generic type. */
	private static byte[] returning(String name, int value, String signature) {
		return Built.type(name, "java/lang/Object", writer -> {
			writer.visitField(Opcodes.ACC_PRIVATE, "kept", "Ljava/util/List;", signature, null).visitEnd();
			Built.method(writer, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "value", "()I", code -> {
				code.visitIntInsn(Opcodes.BIPUSH, value);
				code.visitInsn(Opcodes.IRETURN);
			});
		});
	}

	@Test
	void differencesAreSortedByWhatNamesThem() throws GameException {
		Map<String, byte[]> plain = Built.files("a/Patched.class", returning("a/Patched", 1, null), "a/Same.class", returning("a/Same", 1, null),
				"a/Told.class", returning("a/Told", 1, null));
		Map<String, byte[]> patched = Built.files("a/Patched.class", returning("a/Patched", 2, null), "a/Same.class", returning("a/Same", 1, null),
				"a/Told.class", returning("a/Told", 1, "Ljava/util/List<Ljava/lang/String;>;"), "a/Patched$1.class", Built.type("a/Patched$1"));
		GameCheck.Differences found = GameCheck.compare(plain, patched, Set.of("a/Patched", "a/Patched$1", "a/Same"));
		assertEquals(List.of("a/Patched"), found.changed());
		assertEquals(List.of("a/Patched$1"), found.added());
		assertEquals(List.of("a/Told"), found.restated());
		assertEquals(List.of("a/Same"), found.untouched());
	}

	@Test
	void aChangeThatNothingNamesStopsTheBuild() {
		Map<String, byte[]> plain = Built.files("a/A.class", returning("a/A", 1, null));
		for (Map<String, byte[]> patched : List.of(Built.files("a/A.class", returning("a/A", 2, null)),
				Built.files("a/A.class", returning("a/A", 1, null), "a/New.class", Built.type("a/New")), Map.<String, byte[]>of())) {
			assertThrows(GameException.class, () -> GameCheck.compare(plain, patched, Set.of()));
		}
	}

	private static byte[] record(int access) {
		return Built.type("a/Pair", "java/lang/Record", writer -> writer.visitField(access, "left", "I", null, null).visitEnd());
	}

	@Test
	void theFieldsOfARecordMayBePrivateOnOneSideOnly() throws GameException {
		Map<String, byte[]> plain = Built.files("a/Pair.class", record(Opcodes.ACC_FINAL));
		GameCheck.Differences found = GameCheck.compare(plain, Built.files("a/Pair.class", record(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL)), Set.of());
		assertEquals(List.of("a/Pair"), found.restated());
		assertThrows(GameException.class,
				() -> GameCheck.compare(plain, Built.files("a/Pair.class", record(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL)), Set.of()));
	}

	private static final Names NAMES = Names.parse("names 1\nm f_1_ field_1\nm m_2_ method_2\n");

	private static byte[] using(String field, String method, String text) {
		return Built.type("a/User", "java/lang/Object", writer -> Built.method(writer, Opcodes.ACC_STATIC, "use", "()V", code -> {
			code.visitFieldInsn(Opcodes.GETSTATIC, "a/Other", field, "I");
			code.visitInsn(Opcodes.POP);
			code.visitMethodInsn(Opcodes.INVOKESTATIC, "a/Other", method, "()V", false);
			code.visitLdcInsn(text);
			code.visitInsn(Opcodes.POP);
			code.visitInsn(Opcodes.RETURN);
		}));
	}

	@Test
	void anSrgNameThatIsLeftStopsTheBuild() throws GameException {
		assertEquals(0, GameCheck.noSrgNames(Built.files("a/User.class", using("field_1", "method_2", "plain")), NAMES));
		assertEquals(1, GameCheck.noSrgNames(Built.files("a/User.class", using("field_1", "method_2", "a;f_1_;b")), NAMES));
		for (byte[] left : List.of(using("f_1_", "method_2", ""), using("field_1", "m_2_", ""), using("field_1", "method_2", "m_2_"),
				// A declaration of the game's that kept its name.
				Built.type("a/User", "java/lang/Object", writer -> writer.visitField(0, "f_1_", "I", null, null).visitEnd()))) {
			assertThrows(GameException.class, () -> GameCheck.noSrgNames(Built.files("a/User.class", left, "a/Uses.class", using("f_1_", "x", "")), NAMES));
		}
	}

	@Test
	void aFieldThatForgeNamesLikeOneOfSrgIsItsOwn() throws GameException {
		Map<String, byte[]> classes = Built.files("a/Other.class",
				Built.type("a/Other", "java/lang/Object", writer -> writer.visitField(Opcodes.ACC_STATIC, "f_9_", "I", null, null).visitEnd()),
				"a/User.class", using("f_9_", "method_2", "f_9_"));
		assertEquals(0, GameCheck.noSrgNames(classes, NAMES));
	}

	@Test
	void aClassThatDoesNotVerifyStopsTheBuild() {
		assertDoesNotThrow(() -> GameCheck.verify(Built.files("a/A.class", returning("a/A", 1, null)), ClassBytesSource.EMPTY));
		byte[] broken = Built.type("a/B", "java/lang/Object", writer -> Built.method(writer, Opcodes.ACC_STATIC, "value", "()I",
				code -> code.visitInsn(Opcodes.RETURN)));
		GameException refusal = assertThrows(GameException.class, () -> GameCheck.verify(Built.files("a/B.class", broken), ClassBytesSource.EMPTY));
		assertTrue(refusal.getMessage().contains("a/B.class"), refusal.getMessage());
	}
}
