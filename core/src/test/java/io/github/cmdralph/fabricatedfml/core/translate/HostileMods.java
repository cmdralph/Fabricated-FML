package io.github.cmdralph.fabricatedfml.core.translate;

import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.OBJECT;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mixin;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mod;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.type;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.uses;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.withInterfaces;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** What the tests of mods that mean harm share: the jars, a mod with nothing wrong with it beside them, and a launch with both. */
abstract class HostileMods {
	static final Duration PATIENCE = Duration.ofSeconds(60);

	@TempDir
	Path folder;
	final TranslationFixture fixture = new TranslationFixture();

	Path jar(String name, TestJars jar) throws IOException {
		return jar.write(folder.resolve(name + ".jar"));
	}

	/** A mod with nothing wrong with it, whose checks depend on the game and on {@code java.lang.Object}. */
	Path fine() throws IOException {
		return jar("fine", mod("fine", "", type("fine/Main", "Lapi/Mod;", writer -> {
			uses(writer, "look", "game/Level", "open");
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC, "hash", "()I", null, null);
			code.visitCode();
			code.visitVarInsn(Opcodes.ALOAD, 0);
			code.visitMethodInsn(Opcodes.INVOKESPECIAL, OBJECT, "hashCode", "()I", false);
			code.visitInsn(Opcodes.IRETURN);
			code.visitMaxs(0, 0);
			code.visitEnd();
		})));
	}

	Map<String, Translator.Translated> launch(Path... jars) {
		List<Path> all = new ArrayList<>(List.of(jars));
		return assertTimeoutPreemptively(PATIENCE, () -> fixture.launch(folder.resolve("game"), TestPlatform.parts(false), all));
	}

	/** The verdict of the hostile mod, having seen that the other one is untouched. */
	Verdict beside(TestJars hostile) throws IOException {
		Map<String, Translator.Translated> results = launch(jar("hostile", hostile), fine());
		Verdict fine = results.get("fine").verdict();
		assertEquals(List.of(), fine.broken());
		assertEquals(List.of(), fine.unproven());
		return results.get("hostile").verdict();
	}

	static boolean says(List<String> problems, String what) {
		return problems.stream().anyMatch(problem -> problem.contains(what));
	}

	final Random random = new Random(7);

	/** Characters that JSON has to escape, and that don't compress so well that the jar is refused. */
	String noise(int length) {
		StringBuilder text = new StringBuilder(length);
		for (int i = 0; i < length; i++) text.append((char) (1 + random.nextInt(31)));
		return text.toString();
	}

	/** A mod whose mixin gives {@code game/Level} these interfaces, which it need not have. */
	static TestJars giving(String id, List<String> interfaces, byte[]... more) {
		TestJars jar = mod(id, "[[mixins]]\nconfig = \"" + id + ".json\"",
				withInterfaces(mixin(id + "/mixin/M", List.of("game/Level"), writer -> { }), interfaces.toArray(String[]::new)));
		for (byte[] one : more) jar.bytes(new ClassReader(one).getClassName() + ".class", one);
		// With a plugin it is only a doubt that they aren't there.
		return jar.text(id + ".json", "{\"package\": \"" + id + ".mixin\", \"plugin\": \"" + id + ".Plugin\", \"mixins\": [\"M\"]}");
	}

	List<String> targets(int count, String more) {
		List<String> targets = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			String name = "game/T" + i + more;
			targets.add(name);
			fixture.game.put(name, type(name, null, writer -> { }));
		}
		return targets;
	}

	void assertTooMuch(byte[]... mixins) throws IOException {
		List<String> names = new ArrayList<>();
		for (byte[] mixin : mixins) names.add(new ClassReader(mixin).getClassName());
		String folder = names.get(0).substring(0, names.get(0).lastIndexOf('/'));
		String listed = names.stream().map(name -> "\"" + name.substring(folder.length() + 1) + "\"").collect(Collectors.joining(","));
		TestJars jar = mod("hostile", "[[mixins]]\nconfig = \"h.json\"", mixins)
				.text("h.json", "{\"package\": \"" + folder.replace('/', '.') + "\", \"mixins\": [" + listed + "]}");
		Verdict verdict = assertTimeoutPreemptively(Duration.ofSeconds(30), () -> beside(jar));
		assertTrue(says(verdict.unproven(), "too much"), verdict.unproven().stream().limit(3).toList().toString());
	}
}
