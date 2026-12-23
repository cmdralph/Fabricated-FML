package io.github.cmdralph.fabricatedfml.core.translate;

import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.OBJECT;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.addImplements;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mixin;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.mod;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.type;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.uses;
import static io.github.cmdralph.fabricatedfml.core.translate.TranslationFixture.withInterfaces;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Mods that leave more behind than there is room for, in memory or in the cache: what they may is counted for each jar. */
class HostileSizeTest extends HostileMods {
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
}
