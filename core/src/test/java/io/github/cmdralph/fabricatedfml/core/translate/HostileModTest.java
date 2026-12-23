package io.github.cmdralph.fabricatedfml.core.translate;

import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.OBJECT;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.addImplements;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mixin;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mod;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.type;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.uses;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.withInterfaces;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.Attribute;
import org.objectweb.asm.ByteVector;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/**
 * Mods whose contents are made to harm the launch or the checks of other mods: each ends up with its problems reported, in
 * bounded time and memory, and a mod beside it is checked as if it were alone.
 */
class HostileModTest {
	private static final Duration PATIENCE = Duration.ofSeconds(60);

	@TempDir
	Path folder;
	private final TranslationFixture fixture = new TranslationFixture();

	private Path jar(String name, TestJars jar) throws IOException {
		return jar.write(folder.resolve(name + ".jar"));
	}

	/** A mod with nothing wrong with it, whose checks depend on the game and on {@code java.lang.Object}. */
	private Path fine() throws IOException {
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

	private Map<String, Translator.Translated> launch(Path... jars) {
		List<Path> all = new ArrayList<>(List.of(jars));
		return assertTimeoutPreemptively(PATIENCE, () -> fixture.launch(folder.resolve("game"), TestPlatform.parts(false), all));
	}

	/** The verdict of the hostile mod, having seen that the other one is untouched. */
	private Verdict beside(TestJars hostile) throws IOException {
		Map<String, Translator.Translated> results = launch(jar("hostile", hostile), fine());
		Verdict fine = results.get("fine").verdict();
		assertEquals(List.of(), fine.broken());
		assertEquals(List.of(), fine.unproven());
		return results.get("hostile").verdict();
	}

	private static boolean says(List<String> problems, String what) {
		return problems.stream().anyMatch(problem -> problem.contains(what));
	}

	@Test
	void anAccessTransformerOfManyLinesIsConvertedOnce() throws IOException {
		fixture.game.put("game/Level", type("game/Level", null, writer -> {
			for (int i = 0; i < 4000; i++) writer.visitField(Opcodes.ACC_PRIVATE, "f" + i, "I", null, null).visitEnd();
			writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "open", "I", null, null).visitEnd();
		}));
		// Comments that differ, or the jar would be refused for how well it compresses.
		Random random = new Random(5);
		StringBuilder lines = new StringBuilder();
		for (int i = 0; i < 80_000; i++) lines.append("public game.Level * #").append(Long.toHexString(random.nextLong())).append('\n');
		Path hostile = jar("hostile", mod("hostile", "").text("META-INF/accesstransformer.cfg", lines.toString()));
		Path other = fine();
		Map<String, Translator.Translated> results = assertTimeoutPreemptively(Duration.ofSeconds(20),
				() -> fixture.launch(folder.resolve("game"), TestPlatform.parts(false), List.of(hostile, other)));
		assertEquals(List.of(), results.get("hostile").verdict().broken());
		assertEquals(List.of(), results.get("fine").verdict().broken());
	}

	@Test
	void anAccessTransformerTooLargeToBeRealIsReported() throws IOException {
		StringBuilder lines = new StringBuilder();
		for (int i = 0; i < 1_000_000; i++) lines.append("public game.Level f").append(i).append('\n');
		Verdict verdict = beside(mod("hostile", "").text("META-INF/accesstransformer.cfg", lines.toString()));
		assertTrue(says(verdict.broken(), "access transformer"), verdict.broken().toString());
	}

	@Test
	void anAccessTransformerListedAgainAndAgainIsReadOnce() throws IOException {
		StringBuilder lines = new StringBuilder();
		for (int i = 0; i < 100_000; i++) lines.append("public game.Level f").append(i).append('\n');
		Verdict verdict = beside(mod("hostile", "[[accessTransformers]]\nfile = \"a.cfg\"\n".repeat(200)).text("a.cfg", lines.toString()));
		assertEquals(List.of(), verdict.broken());
	}

	@Test
	void aLineThatCantBeReadIsNotQuotedWhole() throws IOException {
		Verdict verdict = beside(mod("hostile", "").text("META-INF/accesstransformer.cfg", "nonsense " + "x".repeat(1_000_000)));
		assertTrue(says(verdict.broken(), "can't be read"), verdict.broken().toString());
		assertTrue(verdict.broken().get(0).length() < 500, "as long as " + verdict.broken().get(0).length());
	}

	/** The JVM takes its own classes whatever a mod brings, and so must the checks, or one mod could fail all others. */
	@Test
	void aModThatBringsItsOwnObjectClassChangesNothingForOthers() throws IOException {
		ClassWriter object = new ClassWriter(0);
		object.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, OBJECT, null, null, null);
		object.visitEnd();
		beside(mod("hostile", "", object.toByteArray()));
	}

	@Test
	void aModThatBringsTheGamesAndOurClassesChangesNothingForOthers() throws IOException {
		beside(mod("hostile", "", type("game/Level", null, writer -> { }),
				type("io/github/cmdralph/fabricatedfml/core/translate/Translator", null, writer -> { })));
	}

	@Test
	void classesThatAreTheirOwnSupertypesEnd() throws IOException {
		Verdict verdict = beside(mod("hostile", "[[mixins]]\nconfig = \"h.json\"", type("hostile/A", "hostile/B", null, writer -> {
			uses(writer, "one", "hostile/A", "missing");
			uses(writer, "two", "hostile/A", "missing()V");
		}), type("hostile/B", "hostile/A", null, writer -> { }), TranslationFixture.mixinAdding("hostile/mixin/Loop", "hostile/A", "added"))
				.text("h.json", "{\"package\": \"hostile.mixin\", \"mixins\": [\"Loop\"]}"));
		assertFalse(verdict.unproven().isEmpty() && verdict.broken().isEmpty(), "what is missing in a loop is still missing");
	}

	@Test
	void aVeryDeepHierarchyDoesntOverflowTheStack() throws IOException {
		byte[][] classes = new byte[20_000][];
		for (int i = 0; i < classes.length; i++) {
			String superName = i + 1 < classes.length ? "hostile/C" + (i + 1) : "game/Level";
			classes[i] = type("hostile/C" + i, superName, null, i == 0 ? writer -> {
				uses(writer, "deep", "hostile/C0", "open");
				uses(writer, "none", "hostile/C0", "missing()V");
			} : writer -> { });
		}
		Verdict verdict = beside(mod("hostile", "", classes));
		assertFalse(says(verdict.unproven(), "can't be checked"), verdict.unproven().stream().limit(3).toList().toString());
	}

	/** Each of these parses to something else than its entry says, or not at all. */
	@Test
	void classesThatCantBeReadAreReportedAndNothingIsThrown() throws IOException {
		byte[] whole = type("hostile/Whole", "Lapi/Mod;", writer -> uses(writer, "run", "game/Level", "open"));
		TestJars jar = mod("hostile", "").bytes("hostile/Misnamed.class", type("hostile/Other", null, writer -> { }))
				.bytes("hostile/Huge.class", TestJars.classWithAnOversizedAttribute("hostile/Huge")).bytes("hostile/Empty.class", new byte[0])
				.bytes("hostile/Magic.class", new byte[] {(byte) 0xca, (byte) 0xfe, (byte) 0xba, (byte) 0xbe})
				.bytes("hostile/Nested.class", nestedAnnotations());
		Random random = new Random(11);
		for (int i = 0; i < 3000; i++) {
			byte[] data = whole.clone();
			for (int change = random.nextInt(3); change >= 0; change--) data[8 + random.nextInt(data.length - 8)] = (byte) random.nextInt(256);
			jar.bytes("hostile/Torn" + i + ".class", data);
		}
		Verdict verdict = beside(jar);
		assertTrue(says(verdict.unproven(), "hostile/Misnamed.class can't be read as a class"), verdict.unproven().stream().limit(5).toList().toString());
	}

	private static byte[] nestedAnnotations() {
		return type("hostile/Nested", null, writer -> {
			AnnotationVisitor outer = writer.visitAnnotation("Lhostile/A;", true);
			List<AnnotationVisitor> open = new ArrayList<>(List.of(outer));
			for (int i = 0; i < 100_000; i++) open.add(open.get(open.size() - 1).visitArray("v"));
			for (int i = open.size() - 1; i >= 0; i--) open.get(i).visitEnd();
		});
	}

	@Test
	void aClassTooLargeToBeRealIsntParsed() throws IOException {
		ClassWriter writer = new ClassWriter(0);
		new ClassReader(type("hostile/Vast", null, one -> { })).accept(writer, 0);
		byte[] noise = new byte[(1 << 20) + 1];
		new Random(3).nextBytes(noise);
		writer.visitAttribute(new Attribute("Noise") {
			@Override
			protected ByteVector write(ClassWriter classWriter, byte[] code, int codeLength, int maxStack, int maxLocals) {
				return new ByteVector().putByteArray(noise, 0, noise.length);
			}
		});
		Verdict verdict = beside(mod("hostile", "", writer.toByteArray()));
		assertTrue(says(verdict.unproven(), "hostile/Vast.class can't be read as a class"), verdict.unproven().toString());
	}

	@Test
	void problemsWithoutEndAreNotAllKept() throws IOException {
		byte[][] classes = new byte[50][];
		for (int i = 0; i < classes.length; i++) {
			int from = i * 1000;
			classes[i] = type("hostile/C" + i, null, writer -> {
				for (int member = from; member < from + 1000; member++) uses(writer, "m" + member, "game/Level", "gone" + member);
			});
		}
		Verdict verdict = beside(mod("hostile", "", classes));
		assertTrue(verdict.unproven().size() <= 501, verdict.unproven().size() + " problems");
		assertTrue(verdict.unproven().get(verdict.unproven().size() - 1).contains("more"), verdict.unproven().get(verdict.unproven().size() - 1));
	}

	/** About as many references as one class's constant pool holds, in methods about as long as the JVM takes. */
	@Test
	void aFullConstantPoolAndHugeMethodsEnd() throws IOException {
		byte[] full = type("hostile/Full", null, writer -> {
			for (int method = 0; method < 3; method++) {
				MethodVisitor code = writer.visitMethod(Opcodes.ACC_STATIC, "m" + method, "()V", null, null);
				code.visitCode();
				for (int i = 0; i < 6800; i++) {
					code.visitMethodInsn(Opcodes.INVOKESTATIC, "game/Level", "gone" + method + "_" + i, "()V", false);
				}
				for (int i = 0; i < 40_000; i++) code.visitInsn(Opcodes.NOP);
				code.visitInsn(Opcodes.RETURN);
				code.visitMaxs(0, 0);
				code.visitEnd();
			}
		});
		assertTrue(new ClassReader(full).getItemCount() > 60_000, "the pool is not full");
		Verdict verdict = beside(mod("hostile", "", full));
		assertEquals(501, verdict.unproven().size());
	}

	@Test
	void mixinNamesThatLeaveThePackageAreMissing() throws IOException {
		Verdict verdict = beside(mod("hostile", "[[mixins]]\nconfig = \"h.json\"")
				.text("h.json", "{\"required\": true, \"package\": \"hostile.mixin\", \"mixins\": [\"../../evil\", \"..\", \"/abs\"]}"));
		assertTrue(says(verdict.broken(), "not in the jar"), verdict.broken().toString());
	}

	/** Mixin lets nobody load a class whose name starts with a config's package. */
	@Test
	void aMixinPackageThatCoversTheGameIsBroken() throws IOException {
		for (String covering : List.of("game", "game.world", "game.")) {
			Verdict verdict = beside(mod("hostile", "[[mixins]]\nconfig = \"h.json\"").text("h.json", "{\"package\": \"" + covering + "\"}"));
			assertTrue(verdict.broken().toString().contains("no class of the game"), covering + ": " + verdict.broken());
		}
		for (String apart : List.of("gam", "game.mixin", "hostile.game", "", ".")) {
			Verdict verdict = beside(mod("hostile", "[[mixins]]\nconfig = \"h.json\"").text("h.json", "{\"package\": \"" + apart + "\"}"));
			assertEquals(List.of(), verdict.broken(), apart);
		}
	}

	/** A class file may name what no encoding can write, and what the checks say of it is cut anywhere. */
	@Test
	void namesWithHalfACharacterAreKept() throws IOException {
		Path hostile = jar("hostile", mod("hostile", "", type("hostile/Main", null, writer -> uses(writer, "run", "bad/\uD800Gone", "x()V"))));
		Path other = fine();
		Verdict verdict = launch(hostile, other).get("hostile").verdict();
		assertTrue(says(verdict.unproven(), "Gone"), verdict.unproven().toString());
		assertTrue(launch(hostile, other).get("hostile").fromCache());
	}

	private final Random random = new Random(7);

	/** Characters that JSON has to escape, and that don't compress so well that the jar is refused. */
	private String noise(int length) {
		StringBuilder text = new StringBuilder(length);
		for (int i = 0; i < length; i++) text.append((char) (1 + random.nextInt(31)));
		return text.toString();
	}

	/** Few members with long names are as much to keep as many with short ones. */
	@Test
	void longNamesAddedToManyClassesAreNotAllKept() throws IOException {
		List<String> targets = new ArrayList<>();
		for (int i = 0; i < 150; i++) {
			targets.add("game/T" + i);
			fixture.game.put("game/T" + i, type("game/T" + i, null, writer -> { }));
		}
		byte[] mixin = type("hostile/mixin/Everywhere", null, writer -> {
			AnnotationVisitor marker = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
			AnnotationVisitor names = marker.visitArray("targets");
			targets.forEach(target -> names.visit(null, target));
			names.visitEnd();
			marker.visitEnd();
			for (int i = 0; i < 115; i++) writer.visitField(Opcodes.ACC_PUBLIC, i + noise(8_000), "I", null, null).visitEnd();
		});
		Path hostile = jar("hostile", mod("hostile", "[[mixins]]\nconfig = \"h.json\"", mixin)
				.text("h.json", "{\"package\": \"hostile.mixin\", \"mixins\": [\"Everywhere\"]}"));
		Path other = fine();
		assertTrue(says(launch(hostile, other).get("hostile").verdict().unproven(), "too much"));
		assertTrue(launch(hostile, other).get("hostile").fromCache(), "what is stored can be read back");
	}

	@Test
	void longNamesOfMissingClassesAreNotAllKept() throws IOException {
		byte[][] classes = new byte[6][];
		for (int number = 0; number < classes.length; number++) {
			String prefix = "gone/N" + number;
			classes[number] = type("hostile/Main" + number, null, writer -> {
				for (int i = 0; i < 119; i++) uses(writer, "m" + i, prefix + i + noise(8_000), "x()V");
			});
		}
		Path hostile = jar("hostile", mod("hostile", "", classes));
		Path other = fine();
		Verdict verdict = launch(hostile, other).get("hostile").verdict();
		assertTrue(says(verdict.broken(), "more classes of other mods"), verdict.broken().toString());
		assertTrue(verdict.unproven().stream().allMatch(problem -> problem.length() < 1100));
		assertTrue(launch(hostile, other).get("hostile").fromCache(), "what is stored can be read back");
	}

	/** Every mixin names every target, so what they add is the product of the two. */
	@Test
	void whatMixinsAddWithoutEndIsNotAllKept() throws IOException {
		List<String> targets = new ArrayList<>();
		for (int i = 0; i < 3000; i++) {
			targets.add("game/T" + i);
			fixture.game.put("game/T" + i, type("game/T" + i, null, writer -> { }));
		}
		byte[] mixin = type("hostile/mixin/Everywhere", null, writer -> {
			AnnotationVisitor marker = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
			AnnotationVisitor names = marker.visitArray("targets");
			targets.forEach(target -> names.visit(null, target));
			names.visitEnd();
			marker.visitEnd();
			for (int i = 0; i < 3000; i++) writer.visitField(Opcodes.ACC_PUBLIC, "g" + i, "I", null, null).visitEnd();
		});
		Verdict verdict = beside(mod("hostile", "[[mixins]]\nconfig = \"h.json\"", mixin)
				.text("h.json", "{\"package\": \"hostile.mixin\", \"mixins\": [\"Everywhere\"]}"));
		assertTrue(says(verdict.unproven(), "too much"), verdict.unproven().stream().limit(3).toList().toString());
	}

	/** Every mod that uses the class depends on whether they are there. */
	@Test
	void interfacesAddedToAGameClassAreNotChargedToThoseThatUseIt() throws IOException {
		fixture.limits = new Fence.Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 1 << 20);
		List<String> targets = new ArrayList<>(targets(4, ""));
		targets.addAll(List.of("game/Level", OBJECT));
		byte[][] mixins = new byte[targets.size()][];
		StringBuilder listed = new StringBuilder();
		for (int number = 0; number < mixins.length; number++) {
			String prefix = "gone/I" + number + "_";
			mixins[number] = withInterfaces(mixin("hostile/mixin/M" + number, List.of(targets.get(number)), writer -> { }),
					IntStream.range(0, 2000).mapToObj(i -> prefix + i).toArray(String[]::new));
			listed.append(number == 0 ? "" : ",").append("\"M").append(number).append('"');
		}
		Path user = jar("user", mod("user", "", type("user/Main", "Lapi/Mod;", writer -> {
			for (int i = 0; i < targets.size(); i++) uses(writer, "m" + i, targets.get(i), "gone");
		})));
		Path hostile = jar("hostile", mod("hostile", "[[mixins]]\nconfig = \"h.json\"", mixins)
				.text("h.json", "{\"package\": \"hostile.mixin\", \"mixins\": [" + listed + "]}"));
		assertEquals(List.of(), launch(hostile, user).get("user").verdict().broken());
	}

	/** A mod whose mixin gives {@code game/Level} these interfaces, which it need not have. */
	private static TestJars giving(String id, List<String> interfaces, byte[]... more) {
		TestJars jar = mod(id, "[[mixins]]\nconfig = \"" + id + ".json\"",
				withInterfaces(mixin(id + "/mixin/M", List.of("game/Level"), writer -> { }), interfaces.toArray(String[]::new)));
		for (byte[] one : more) jar.bytes(new ClassReader(one).getClassName() + ".class", one);
		// With a plugin it is only a doubt that they aren't there.
		return jar.text(id + ".json", "{\"package\": \"" + id + ".mixin\", \"plugin\": \"" + id + ".Plugin\", \"mixins\": [\"M\"]}");
	}

	/** Everyone who uses the class has to look at them, so the jar that brings them is the one to go. */
	@Test
	void interfacesWithLongNamesAreChargedToTheirWholeJar() throws IOException {
		Path below = jar("below", mod("below", "", type("below/Main", "game/Level", "Lapi/Mod;", writer -> { })));
		TestJars inner = giving("inner", IntStream.range(0, 20).mapToObj(i -> "gone/A" + i + noise(8_000)).toList());
		TestJars hostile = giving("hostile", IntStream.range(0, 20).mapToObj(i -> "gone/B" + i + noise(8_000)).toList())
				.text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("inner", "1", "inner.jar")).bytes("inner.jar", inner.toBytes());
		Map<String, Translator.Translated> results = launch(jar("hostile", hostile), below);
		assertEquals(List.of(), results.get("below").verdict().broken());
		for (String id : List.of("hostile", "inner")) {
			assertTrue(says(results.get(id).verdict().broken(), "more interfaces"), results.get(id).verdict().toString());
		}
	}

	@Test
	void moreInterfacesForOneClassThanRealModsGiveAreRefused() throws IOException {
		Path below = jar("below", mod("below", "", type("below/Main", "game/Level", "Lapi/Mod;", writer -> { })));
		Map<String, Translator.Translated> results = launch(jar("hostile", giving("hostile", IntStream.range(0, 1100).mapToObj(i -> "gone/I" + i).toList())), below);
		assertEquals(List.of(), results.get("below").verdict().broken());
		assertTrue(says(results.get("hostile").verdict().broken(), "more interfaces"), results.get("hostile").verdict().toString());
		results = launch(jar("many", giving("many", IntStream.range(0, 100).mapToObj(i -> "gone/I" + i).toList())), below);
		assertEquals(List.of(), results.get("many").verdict().broken());
	}

	/** Any mod may name them, as optional ones it looks for, and then has them all in memory. */
	@Test
	void aJarWhoseClassesHaveMembersWithoutEndIsRefused() throws IOException {
		TestJars hostile = mod("hostile", "", type("hostile/Main", "Lapi/Mod;", writer -> { }));
		for (int i = 0; i < 12; i++) {
			hostile.bytes("optional/T" + i + ".class", type("optional/T" + i, null, writer -> {
				for (int field = 0; field < 60_000; field++) writer.visitField(Opcodes.ACC_PUBLIC, "f" + field, "I", null, null).visitEnd();
			}));
		}
		for (int launch = 0; launch < 2; launch++) assertEquals(List.of(Fence.TOO_LARGE), beside(hostile).broken());
	}

	/** All of a jar's classes are there for others to name, whichever of its mods they are in. */
	@Test
	void theMembersOfAllThatAJarBundlesCountTogether() throws IOException {
		TestJars hostile = mod("hostile", "");
		List<String> bundled = new ArrayList<>();
		for (int number = 0; number < 6; number++) {
			String id = "part" + number;
			byte[][] classes = new byte[2][];
			for (int i = 0; i < classes.length; i++) {
				classes[i] = type("optional/" + id + i, null, writer -> {
					for (int field = 0; field < 60_000; field++) writer.visitField(Opcodes.ACC_PUBLIC, "f" + field, "I", null, null).visitEnd();
				});
			}
			hostile.bytes(id + ".jar", mod(id, "", classes).toBytes());
			bundled.add(TranslationFixture.bundle(id, "1", id + ".jar").replace("{\"jars\": [", "").replace("]}", ""));
		}
		hostile.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", bundled) + "]}");
		assertEquals(List.of(Fence.TOO_LARGE), beside(hostile).broken());
	}

	/** Java loads no class from a file that holds another. */
	@Test
	void aClassUnderAnothersNameIsNotThere() throws IOException {
		Path hostile = jar("hostile", mod("hostile", "").bytes("optional/Type.class", type("optional/Other", null, writer -> uses(writer, "run", "game/Level", "open"))));
		Path user = jar("user", mod("user", "", type("user/Main", "Lapi/Mod;", writer -> uses(writer, "<clinit>", "optional/Type", "run()V"))));
		Map<String, Translator.Translated> results = launch(hostile, user);
		assertTrue(says(results.get("user").verdict().broken(), "there is no class optional/Type"), results.get("user").verdict().toString());
		assertEquals(List.of(), results.get("hostile").verdict().broken());
	}

	/** Long texts make a class large that is as good as any other. */
	@Test
	void aModWithAVeryLargeClassIsNotBroken() throws IOException {
		byte[] data = type("good/Data", null, writer -> {
			uses(writer, "load", "game/Level", "open");
			for (int i = 0; i < 20; i++) {
				writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "text" + i, "Ljava/lang/String;", null, noise(60_000)).visitEnd();
			}
		});
		Path good = jar("good", mod("good", "", data, type("good/Main", "Lapi/Mod;", writer -> uses(writer, "<clinit>", "good/Data", "load()V"))));
		Path user = jar("user", mod("user", "", type("user/Main", "Lapi/Mod;", writer -> uses(writer, "<clinit>", "good/Data", "load()V"))));
		launch(good, user).values().forEach(one -> assertEquals(List.of(), one.verdict().broken()));
	}

	/** The interfaces a mixin gives are few and have short names; those they extend are the others' to look at as well. */
	@Test
	void whatGivenInterfacesExtendIsNotChargedToThoseThatUseTheClass() throws IOException {
		byte[][] interfaces = new byte[5][];
		List<String> names = new ArrayList<>(List.of("gone/First"));
		for (int i = 0; i < interfaces.length; i++) {
			String name = "hostile/I" + i;
			ClassWriter writer = new ClassWriter(0);
			writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, name, null, OBJECT,
					IntStream.range(0, 110).mapToObj(number -> name + "/" + number + "x".repeat(8_000)).toArray(String[]::new));
			interfaces[i] = writer.toByteArray();
			names.add(name);
		}
		Path below = jar("below", mod("below", "", type("below/Main", "game/Level", "Lapi/Mod;", writer -> uses(writer, "run", "below/Main", "gone()V"))));
		assertEquals(List.of(), launch(jar("hostile", giving("hostile", names, interfaces)), below).get("below").verdict().broken());
	}

	/** Short names are as much to keep for the others as longer ones. */
	@Test
	void interfacesWithoutEndAreNotAllAdded() throws IOException {
		byte[][] mixins = new byte[2][];
		for (int number = 0; number < mixins.length; number++) {
			String prefix = "I" + number + "_";
			mixins[number] = withInterfaces(mixin("m/M" + number, targets(1, ""), writer -> { }),
					IntStream.range(0, 22_000).mapToObj(i -> prefix + i).toArray(String[]::new));
		}
		Verdict verdict = beside(mod("hostile", "[[mixins]]\nconfig = \"h.json\"", mixins).text("h.json", "{\"package\": \"m\", \"mixins\": [\"M0\", \"M1\"]}"));
		assertTrue(says(verdict.broken(), "more interfaces"), verdict.unproven().stream().limit(3).toList().toString());
	}

	/** The result is stored before it is measured, so it has to be measured again when it is found. */
	@Test
	void whatIsTooLargeToKeepIsSoAtTheNextLaunchToo() throws IOException {
		Path hostile = jar("hostile", mod("hostile", "", type("hostile/Main", null, writer -> {
			for (int i = 0; i < 9000; i++) uses(writer, "m" + i, "gone/N" + i, "x()V");
		})));
		Path other = fine();
		fixture.limits = new Fence.Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 1 << 20);
		for (int launch = 0; launch < 2; launch++) {
			Map<String, Translator.Translated> results = launch(hostile, other);
			assertEquals(List.of(Fence.TOO_LARGE), results.get("hostile").verdict().broken(), "launch " + launch);
		}
	}

	/** Each of these characters takes six in the entry's record, which is written, hashed and read again. */
	@Test
	void namesThatAreLongerInTheCacheCountAsLongAsTheyAreThere() throws IOException {
		Path hostile = jar("hostile", mod("hostile", "", type("hostile/Main", null, writer -> {
			for (int i = 0; i < 100; i++) uses(writer, "m" + i, "gone/" + "\u0001".repeat(8000) + i, "x()V");
		})));
		Path other = fine();
		fixture.limits = new Fence.Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 4 << 20);
		for (int launch = 0; launch < 2; launch++) {
			Map<String, Translator.Translated> results = launch(hostile, other);
			assertEquals(List.of(Fence.TOO_LARGE), results.get("hostile").verdict().broken(), "launch " + launch);
		}
	}

	/** Or it would be there at a later launch, and not at the first. */
	@Test
	void whatTheCacheHasOfAJarThatRunsOutIsNotUsedEither() throws IOException {
		Path hostile = jar("hostile", mod("hostile", "", type("hostile/Main", null, writer -> {
			for (int i = 0; i < 9000; i++) uses(writer, "m" + i, "gone/N" + i, "x()V");
		})).text("META-INF/jarjar/metadata.json", TranslationFixture.bundle("part", "1", "part.jar")).bytes("part.jar", mod("part", "").toBytes()));
		Path other = fine();
		assertEquals(List.of(), launch(hostile, other).get("hostile").verdict().broken());
		try (Stream<Path> entries = Files.list(folder.resolve("game/.fabricated-fml/cache/v1/entries"))) {
			for (Path entry : entries.filter(one -> one.getFileName().toString().startsWith("hostile-")).toList()) Files.delete(entry.resolve("entry.json"));
		}
		fixture.limits = new Fence.Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 1 << 20);
		Map<String, Translator.Translated> results = launch(hostile, other);
		for (String id : List.of("hostile", "part")) assertEquals(List.of(Fence.TOO_LARGE), results.get(id).verdict().broken(), id);
		assertEquals(List.of(), results.get("fine").verdict().broken());
	}

	/** What is known of it from the launch before is of no use beside another mod that adds to the game, and isn't kept. */
	@Test
	void whatIsKnownFromBeforeIsNotCountedWhereItIsOfNoUse() throws IOException {
		Path large = jar("large", mod("large", "", type("large/Main", null, writer -> {
			for (int i = 0; i < 2500; i++) uses(writer, "m" + i, "gone/N" + i, "x()V");
		})));
		Path adder = jar("adder", mod("adder", "[[mixins]]\nconfig = \"adder.json\"", TranslationFixture.mixinAdding("adder/mixin/LevelMixin", "game/Level", "more"))
				.text("adder.json", "{\"package\": \"adder.mixin\", \"mixins\": [\"LevelMixin\"]}"));
		fixture.limits = new Fence.Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 700 << 10);
		assertEquals(List.of(), launch(large).get("large").verdict().broken());
		assertEquals(List.of(), launch(large, adder).get("large").verdict().broken());
		fixture.limits = new Fence.Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 350 << 10);
		assertEquals(List.of(Fence.TOO_LARGE), launch(large, adder).get("large").verdict().broken(), "it is too small to tell");
	}

	/** What it opens in the game has to be kept for the others' checks as well. */
	@Test
	void whatAnAccessTransformerOpensCountsAtTheNextLaunchToo() throws IOException {
		fixture.game.put("game/Level", type("game/Level", null, writer -> {
			for (int i = 0; i < 3500; i++) writer.visitField(Opcodes.ACC_PRIVATE, "f" + i, "I", null, null).visitEnd();
			writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "open", "I", null, null).visitEnd();
		}));
		Path hostile = jar("hostile", mod("hostile", "", type("hostile/Main", null, writer -> {
			for (int i = 0; i < 2000; i++) uses(writer, "m" + i, "gone/N" + i, "x()V");
		})).text("META-INF/accesstransformer.cfg", "public game.Level *\n"));
		Path other = fine();
		fixture.limits = new Fence.Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 1 << 19);
		for (int launch = 0; launch < 2; launch++) {
			Map<String, Translator.Translated> results = launch(hostile, other);
			assertEquals(List.of(Fence.TOO_LARGE), results.get("hostile").verdict().broken(), "launch " + launch);
		}
	}

	/** Another mod may have a class of the same name, whose checks read the one that is used. */
	@Test
	void aFileFarLargerThanAnyClassIsNotReadAsOne() throws IOException {
		byte[] noise = new byte[17 << 20];
		random.nextBytes(noise);
		Path jar = jar("huge", mod("huge", "").bytes("shared/Tool.class", noise).bytes("shared/Small.class", new byte[] { 1 }));
		try (JarPool pool = new JarPool()) {
			OpenJars open = new OpenJars(List.of(jar), pool);
			assertThrows(ArchiveException.class, () -> open.read("shared/Tool"));
			assertEquals(1, open.read("shared/Small").length);
		}
	}

	/** A Fabric mod's classes come first, so the other jar's copy isn't the one used either. */
	@Test
	void aCopyThatIsNotUsedIsNoReason() throws IOException {
		fixture.fabric.put("shared/Tool", type("shared/Tool", null, writer -> uses(writer, "one", "game/Level", "secret")));
		Path first = jar("first", mod("first", "", type("shared/Tool", null, writer -> uses(writer, "one", "game/Level", "open"))));
		Path second = jar("second", mod("second", "", type("shared/Tool", null, writer -> { })));
		assertEquals(Set.of(), launch(first, second).get("second").copied());
	}

	/** Reading them would be work on this mod, however large the other jar made them. */
	@Test
	void copiesInAnotherJarAreNotReadToTellThemApart() throws IOException {
		Path first = jar("first", mod("first", "", type("shared/Tool", null, writer -> uses(writer, "one", "game/Level", "open"))));
		Path second = jar("second", mod("second", "", type("shared/Tool", null, writer -> { })));
		assertEquals(1, launch(first, second).get("second").copied().size());
		fixture.read.clear();
		Translator.Translated again = launch(first, second).get("second");
		assertTrue(again.fromCache());
		assertEquals(1, again.copied().size());
		assertEquals(Set.of(), fixture.read);
	}

	/** Within every limit of its own, but a jar of a hundred such mods would keep it all at once. */
	@Test
	void whatIsKeptOfAJarIsLimited() throws IOException {
		TestJars jar = mod("hostile", "");
		List<String> bundled = new ArrayList<>();
		for (int number = 0; number < 4; number++) {
			String id = "part" + number;
			byte[] mixin = type(id + "/mixin/Wide", null, writer -> {
				AnnotationVisitor marker = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
				AnnotationVisitor names = marker.visitArray("targets");
				names.visit(null, "game/Level");
				names.visitEnd();
				marker.visitEnd();
				for (int i = 0; i < 5000; i++) writer.visitField(Opcodes.ACC_PRIVATE, id + "_" + i, "I", null, null).visitEnd();
			});
			jar.bytes(id + ".jar", mod(id, "[[mixins]]\nconfig = \"" + id + ".json\"", mixin)
					.text(id + ".json", "{\"package\": \"" + id + ".mixin\", \"mixins\": [\"Wide\"]}").toBytes());
			bundled.add("{\"identifier\": {\"group\": \"g\", \"artifact\": \"" + id + "\"}, \"version\": {\"range\": \"[1,)\", \"artifactVersion\": \"1\"}, \"path\": \""
					+ id + ".jar\"}");
		}
		jar.text("META-INF/jarjar/metadata.json", "{\"jars\": [" + String.join(",", bundled) + "]}");
		assertEquals(List.of(), beside(jar).broken());
		fixture.limits = new Fence.Limits(Duration.ofSeconds(15), Duration.ofSeconds(60), 1 << 20);
		assertEquals(List.of(Fence.TOO_LARGE), beside(jar).broken());
	}

	/** Many configs that name the same classes and one large refmap read them once for each. */
	@Test
	void manyConfigsOfTheSameMixinsEnd() throws IOException {
		StringBuilder toml = new StringBuilder();
		List<String> names = new ArrayList<>();
		TestJars jar;
		byte[][] classes = new byte[1000][];
		for (int i = 0; i < classes.length; i++) {
			names.add("\"M" + i + "\"");
			classes[i] = TranslationFixture.mixinAdding("hostile/mixin/M" + i, "game/Level", "m" + i);
		}
		String config = "{\"package\": \"hostile.mixin\", \"refmap\": \"big.json\", \"mixins\": [" + String.join(",", names) + "]}";
		for (int i = 0; i < 256; i++) toml.append("[[mixins]]\nconfig = \"h").append(i).append(".json\"\n");
		jar = mod("hostile", toml.toString(), classes);
		for (int i = 0; i < 256; i++) jar.text("h" + i + ".json", config);
		StringBuilder refmap = new StringBuilder("{\"mappings\": {\"x\": {\"a0\": \"b\"");
		for (int i = 1; i < 300_000; i++) refmap.append(",\"a").append(i).append("\": \"").append(i).append('"');
		jar.text("big.json", refmap.append("}}}").toString());
		Path hostile = jar("hostile", jar);
		Path other = fine();
		Map<String, Translator.Translated> results = assertTimeoutPreemptively(Duration.ofSeconds(30),
				() -> fixture.launch(folder.resolve("game"), TestPlatform.parts(false), List.of(hostile, other)));
		assertTrue(says(results.get("hostile").verdict().unproven(), "too much"), "the configs are all read");
		assertEquals(List.of(), results.get("fine").verdict().unproven());
	}

	/** What was looked at when the jar was found must be what is checked, or a result would be kept for the wrong jar. */
	@Test
	void aJarReplacedBeforeItIsCheckedIsReportedAndNothingIsKept() throws IOException {
		Path jar = jar("hostile", mod("hostile", ""));
		byte[] before = Files.readAllBytes(jar);
		TranslationCache cache = new TranslationCache(folder.resolve("game"), true, true);
		Discovery discovery = new Discovery(TestPlatform.PLATFORM, cache);
		discovery.add(jar);
		jar("hostile", mod("hostile", "", type("hostile/Swapped", null, writer -> uses(writer, "run", "game/Level", "gone"))));

		Translator.Translated result = translate(cache, discovery).get(0);
		assertTrue(says(result.verdict().broken(), "changed"), result.verdict().broken().toString());

		Files.write(jar, before);
		assertEquals(List.of(), launch(jar).get("hostile").verdict().broken());
		assertFalse(launch(jar).get("hostile").verdict().broken().stream().anyMatch(problem -> problem.contains("changed")));
	}

	/** Another program may take a jar away or write it anew at any moment. */
	@Test
	void aJarThatIsGoneIsReportedAndNoOther() throws IOException {
		List<Path> jars = List.of(jar("deleted", mod("deleted", "")), jar("cut", mod("cut", "")), fine(), jar("late", mod("late", "")));
		TranslationCache cache = new TranslationCache(folder.resolve("game"), true, true);
		Discovery discovery = new Discovery(TestPlatform.PLATFORM, cache);
		jars.forEach(discovery::add);
		Files.delete(jars.get(0));
		Files.write(jars.get(1), Arrays.copyOf(Files.readAllBytes(jars.get(1)), 40));
		List<Translator.Translated> results = translate(cache, discovery, jars.get(3));
		assertEquals(List.of("deleted", "cut", "late"), results.stream().map(one -> one.mod().file().first().id()).toList());
		assertTrue(results.stream().allMatch(one -> one.lost() && says(one.verdict().broken(), "changed")));
	}

	/** The game's file system takes some names for others and throws at some. */
	@Test
	void anAccessTransformerOfNamesThatAreNoneIsReported() throws IOException {
		for (String name : List.of("game.\0", "game..Level", ".game.Level", "game.Level.")) {
			Verdict verdict = beside(mod("hostile", "[[accessTransformers]]\nfile = \"at.cfg\"").text("at.cfg", "public " + name + " *"));
			assertTrue(says(verdict.broken(), "names no class"), name + ": " + verdict.broken());
		}
	}

	/** Each pattern takes three bytes in the class and a long time to compile. */
	@Test
	void aPatternNamedAgainAndAgainIsNotReadToTheEnd() throws IOException {
		assertStopsChecking("()V", Collections.nCopies(60_000, "/" + "(a|b)?".repeat(110) + "/"), 5);
	}

	@Test
	void aHandlerOfManyParametersIsNotReadToTheEnd() throws IOException {
		fixture.game.put("game/Level", type("game/Level", null, writer -> {
			writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "open", "I", null, null).visitEnd();
			for (int i = 0; i < 1000; i++) uses(writer, "m" + i, "game/Level", "open");
		}));
		assertStopsChecking("(" + ("L" + "x".repeat(28) + ";").repeat(255) + ")V", IntStream.range(0, 1000).mapToObj(i -> "m" + i).toList(), 40);
	}

	/** What @Implements adds counts too, for every target. */
	@Test
	void longNamesOfSoftInterfacesAreNotAllKept() throws IOException {
		List<String> interfaces = new ArrayList<>();
		for (int i = 0; i < 10; i++) interfaces.add("soft/I" + i + "x".repeat(50_000));
		List<String> targets = targets(200, "");
		Verdict verdict = beside(mod("hostile", "[[mixins]]\nconfig = \"h.json\"", mixin("hostile/mixin/Soft", targets, writer -> addImplements(writer, interfaces)))
				.text("h.json", "{\"package\": \"hostile.mixin\", \"mixins\": [\"Soft\"]}"));
		assertTrue(says(verdict.broken(), "more interfaces"), verdict.toString());
	}

	/** A mixin's own type becomes the target's, so a short descriptor may turn into a very long one. */
	@Test
	void aMixinNamedAgainAndAgainInADescriptorIsNotAllKept() throws IOException {
		List<String> targets = targets(1, "x".repeat(8_000));
		assertTooMuch(mixin("m/A", targets, writer -> {
			for (int i = 0; i < 10; i++) writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "add" + i, "(" + "Lm/A;".repeat(255) + ")V", null, null).visitEnd();
		}));
	}

	@Test
	void manyMethodsOfManySoftInterfacesAreNotLookedThrough() throws IOException {
		List<String> interfaces = IntStream.range(0, 15_000).mapToObj(i -> "game/I" + i).toList();
		interfaces.forEach(name -> fixture.game.put(name, type(name, null, writer -> { })));
		assertTooMuch(mixin("m/A", targets(1, ""), writer -> {
			addImplements(writer, interfaces);
			for (int i = 0; i < 20_000; i++) writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "a" + i, "()V", null, null).visitEnd();
		}));
	}

	/** For each name that isn't there, all that the mod's mixins add is looked through. */
	@Test
	void missingNamesAmongManyAddedOnesAreNotAllLookedFor() throws IOException {
		byte[] adds = mixin("m/A", targets(1, ""), writer -> {
			for (int i = 0; i < 40_000; i++) writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "a" + i, "()V", null, null).visitEnd();
		});
		byte[] misses = mixin("m/B", targets(1, ""), writer -> inject(writer, "h", "()V", Collections.nCopies(20_000, "gone")));
		assertTooMuch(adds, misses);
	}

	private List<String> targets(int count, String more) {
		List<String> targets = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			String name = "game/T" + i + more;
			targets.add(name);
			fixture.game.put(name, type(name, null, writer -> { }));
		}
		return targets;
	}

	private static void inject(ClassWriter writer, String name, String desc, List<String> methods) {
		MethodVisitor code = writer.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, name, desc, null, null);
		AnnotationVisitor inject = code.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
		AnnotationVisitor names = inject.visitArray("method");
		methods.forEach(method -> names.visit(null, method));
		names.visitEnd();
		AnnotationVisitor ats = inject.visitArray("at");
		AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
		at.visit("value", "HEAD");
		at.visitEnd();
		ats.visitEnd();
		inject.visitEnd();
		code.visitCode();
		code.visitInsn(Opcodes.RETURN);
		code.visitMaxs(0, 0);
		code.visitEnd();
	}

	private void assertTooMuch(byte[]... mixins) throws IOException {
		List<String> names = new ArrayList<>();
		for (byte[] mixin : mixins) names.add(new ClassReader(mixin).getClassName());
		String folder = names.get(0).substring(0, names.get(0).lastIndexOf('/'));
		String listed = names.stream().map(name -> "\"" + name.substring(folder.length() + 1) + "\"").collect(Collectors.joining(","));
		TestJars jar = mod("hostile", "[[mixins]]\nconfig = \"h.json\"", mixins)
				.text("h.json", "{\"package\": \"" + folder.replace('/', '.') + "\", \"mixins\": [" + listed + "]}");
		Verdict verdict = assertTimeoutPreemptively(Duration.ofSeconds(30), () -> beside(jar));
		assertTrue(says(verdict.unproven(), "too much"), verdict.unproven().stream().limit(3).toList().toString());
	}

	private void assertStopsChecking(String handler, List<String> methods, int handlers) throws IOException {
		assertTooMuch(mixin("hostile/mixin/Busy", List.of("game/Level"), writer -> {
			for (int i = 0; i < handlers; i++) inject(writer, "h" + i, handler, methods);
		}));
	}

	private List<Translator.Translated> translate(TranslationCache cache, Discovery discovery, Path... deletedLater) throws IOException {
		try (JarPool pool = new JarPool()) {
			OpenJars open = new OpenJars(discovery.mods().stream().map(ModJar::path).toList(), pool);
			for (Path jar : deletedLater) Files.delete(jar);
			World world = new World(fixture.game::get, ClassBytesSource.EMPTY, open, fixture.tweaks, new HashMap<>(), fixture::fabricHas, fixture.packages::contains);
			return new Translator(TestPlatform.PLATFORM, TranslationFixture.seams(), cache, TestPlatform.parts(false))
					.translate(discovery.mods(), discovery.mods(), List.of(), open, world, Set.of());
		}
	}

	/** A mod's own copy of a class the JDK has too is the one it gets, but for java.*. */
	@Test
	void aBundledCopyOfAClassOutsideJavaIsUsed() throws IOException {
		TestJars jar = mod("hostile", "", type("org/xml/sax/InputSource", null, writer -> uses(writer, "newer", "game/Level", "open")),
				type("own/Main", "Lapi/Mod;", writer -> uses(writer, "run", "org/xml/sax/InputSource", "newer()V")));
		Verdict verdict = beside(jar);
		assertEquals(List.of(), verdict.broken());
		assertEquals(List.of(), verdict.unproven());
	}

	@Test
	void aMixinOfManyMembersIntoManyTargetsIsNotCheckedToTheEnd() throws IOException {
		byte[] mixin = type("hostile/mixin/Everywhere", null, writer -> {
			writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Pseudo;", false).visitEnd();
			AnnotationVisitor marker = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
			AnnotationVisitor names = marker.visitArray("targets");
			for (int i = 0; i < 10_000; i++) names.visit(null, "gone/T" + i);
			names.visitEnd();
			marker.visitEnd();
			for (int i = 0; i < 6000; i++) writer.visitField(Opcodes.ACC_PUBLIC, "g" + i, "I", null, null).visitEnd();
		});
		Verdict verdict = beside(mod("hostile", "[[mixins]]\nconfig = \"h.json\"", mixin)
				.text("h.json", "{\"package\": \"hostile.mixin\", \"mixins\": [\"Everywhere\"]}"));
		assertTrue(says(verdict.unproven(), "too much"), verdict.unproven().stream().limit(3).toList().toString());
	}

	@Test
	void theNumberOfProblemsComesFirstAndIsNotMadeUp() {
		List<String> few = new ArrayList<>();
		for (int i = 0; i < 12; i++) few.add("p" + i);
		assertTrue(Verdict.shorten(few).startsWith("12 problems, among them: p0; p1; "), Verdict.shorten(few));
		few.set(11, Verdict.MORE);
		assertTrue(Verdict.shorten(few).startsWith("more than 11 problems, among them: p0; p1; "), Verdict.shorten(few));
		assertEquals("p0; p1", Verdict.shorten(few.subList(0, 2)));
	}

	/** The verdict of a jar whose checks go on far longer than a mod's do, and is the same at the next launch. */
	private void assertTakesTooLong(TestJars hostile) throws IOException {
		fixture.limits = new Fence.Limits(Duration.ofSeconds(1), Duration.ofSeconds(30), 64 << 20);
		for (int launch = 0; launch < 2; launch++) assertEquals(List.of(Fence.TOO_LONG), beside(hostile).broken());
	}

	/** Each entry of the table is one line of code to follow. */
	@Test
	void aLongTableOfHandlersTakesTooLong() throws IOException {
		TestJars jar = mod("hostile", "");
		for (int number = 0; number < 4; number++) {
			String name = "hostile/Main" + number;
			jar.bytes(name + ".class", type(name, "Lapi/Mod;", writer -> {
				MethodVisitor code = writer.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
				code.visitCode();
				Label start = new Label();
				Label end = new Label();
				Label handler = new Label();
				for (int i = 0; i < 60_000; i++) code.visitTryCatchBlock(start, end, handler, null);
				code.visitLabel(start);
				code.visitInsn(Opcodes.NOP);
				code.visitLabel(end);
				code.visitInsn(Opcodes.ACONST_NULL);
				code.visitLabel(handler);
				for (int i = 0; i < 60_000; i++) code.visitInsn(Opcodes.NOP);
				code.visitInsn(Opcodes.POP);
				code.visitInsn(Opcodes.RETURN);
				code.visitMaxs(1, 0);
				code.visitEnd();
			}));
		}
		assertTakesTooLong(jar);
	}

	@Test
	void aLongAccessTransformerTakesTooLong() throws IOException {
		fixture.game.put("game/Wide", type("game/Wide", null, writer -> {
			for (int i = 0; i < 5_000; i++) writer.visitField(Opcodes.ACC_PRIVATE, "f" + i, "I", null, null).visitEnd();
		}));
		StringBuilder lines = new StringBuilder();
		for (int i = 0; i < 90_000; i++) lines.append("public game.Wide n").append(i).append(random.nextInt(1 << 20)).append('\n');
		assertTakesTooLong(mod("hostile", "[[accessTransformers]]\nfile = \"at.cfg\"").text("at.cfg", lines.toString()));
	}

	/** So too is finding out which of a jar's classes another has a copy of, before anything is translated and at every launch. */
	@Test
	void lookingForCopiesOfClassesIsWorkOnTheJar() throws IOException {
		Set<String> threads = ConcurrentHashMap.newKeySet();
		TranslationFixture watched = new TranslationFixture() {
			@Override
			boolean fabricHas(String name) {
				threads.add(Thread.currentThread().getName());
				return super.fabricHas(name);
			}
		};
		List<Path> jars = List.of(fine());
		for (int launch = 0; launch < 2; launch++) {
			Map<String, Translator.Translated> results = watched.launch(folder.resolve("game"), TestPlatform.parts(false), jars);
			assertEquals(launch == 1, results.get("fine").fromCache());
			assertEquals(Set.of("Fabricated-FML check"), threads);
			threads.clear();
		}
	}

	/** Parsed, a mixin takes forty times what it does in its file, and those of a config are all kept at once. */
	@Test
	void manyLargeMixinsAreNotAllParsed() throws IOException {
		byte[][] mixins = new byte[12][];
		for (int number = 0; number < mixins.length; number++) {
			mixins[number] = mixin("m/M" + number, targets(1, ""), writer -> {
				MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "a", "()V", null, null);
				code.visitCode();
				code.visitInsn(Opcodes.RETURN);
				code.visitMaxs(0, 0);
				code.visitAttribute(new Attribute("Filler") {
					@Override
					protected ByteVector write(ClassWriter owner, byte[] bytes, int length, int maxStack, int maxLocals) {
						byte[] filler = new byte[900_000];
						random.nextBytes(filler);
						return new ByteVector().putByteArray(filler, 0, filler.length);
					}
				});
				code.visitEnd();
			});
		}
		assertTooMuch(mixins);
	}

	@Test
	void aRefmapWithAReferenceLongerThanAnyNameIsNotUsed() throws IOException {
		Verdict verdict = beside(mod("hostile", "[[mixins]]\nconfig = \"h.json\"", mixin("m/A", List.of("k"), writer -> { }))
				.text("h.json", "{\"package\": \"m\", \"refmap\": \"r.json\", \"mixins\": [\"A\"]}")
				.text("r.json", "{\"mappings\": {\"m/A\": {\"k\": \"game/" + "x".repeat(9_000) + "\"}}}"));
		assertTrue(says(verdict.unproven(), "a reference is too long"), verdict.unproven().toString());
	}

	@Test
	void aMixinPackageLongerThanAnyFileNameIsRefused() throws IOException {
		String names = IntStream.range(0, 5_000).mapToObj(i -> "\"M" + i + "\"").collect(Collectors.joining(","));
		Verdict verdict = beside(mod("hostile", "[[mixins]]\nconfig = \"h.json\"")
				.text("h.json", "{\"package\": \"" + "x".repeat(300_000) + "\", \"mixins\": [" + names + "]}"));
		assertTrue(says(verdict.broken(), "its package is too long"), verdict.broken().toString());
	}
}
