package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.Fence;
import io.github.cmdralph.fabricatedfml.core.archive.ArchiveLimits;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.testutil.TestJars;

/** Mixin classes of a few hundred kilobytes that are made to take as long as they can. */
class HostileNamesTest {
	private static final Names NAMES = Names.parse("names 1\nm m_1_ method_1\n");
	private static final Duration LIMIT = Duration.ofMillis(300);

	@TempDir
	Path folder;

	private static ClassWriter mixin() {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "mod/Mixin", null, "java/lang/Object", null);
		writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false).visitEnd();
		return writer;
	}

	/** One injector whose selectors name one string this often. */
	private static ClassWriter selectors(String selector, int times) {
		ClassWriter writer = mixin();
		AnnotationVisitor inject = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "handle", "()V", null, null)
				.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
		AnnotationVisitor methods = inject.visitArray("method");
		for (int i = 0; i < times; i++) methods.visit(null, selector);
		methods.visitEnd();
		inject.visitEnd();
		return writer;
	}

	/** Renames a jar of this mixin, which has a refmap, under the fence; the problem that the fence found, or null. */
	private String renamed(ClassWriter mixin, Duration limit) throws IOException {
		mixin.visitEnd();
		Path jar = TestJars.create()
				.text("mod.mixins.json", "{\"refmap\": \"mod.refmap.json\"}")
				.text("mod.refmap.json", "{\"mappings\": {\"mod/Mixin\": {\"key\": \"value\"}}}")
				.bytes("mod/Mixin.class", mixin.toByteArray())
				.write(folder.resolve("in.jar"));
		Fence fence = new Fence(new Fence.Limits(limit, Duration.ofSeconds(60), 1000));
		return fence.run(List.of("in.jar"), () -> null, (nothing, part) -> {
			try (SafeArchive archive = SafeArchive.open(jar, ArchiveLimits.DEFAULTS)) {
				return JarRenamer.rename(archive, folder.resolve("out.jar"), NAMES, type -> List.of(), List.of("mod.mixins.json"), List.of());
			}
		}, report -> 0).get(0).problem();
	}

	private static boolean isStillAtWork() {
		return Thread.getAllStackTraces().keySet().stream().anyMatch(thread -> thread.getName().equals("Fabricated-FML check") && thread.isAlive());
	}

	@Test
	void theFenceStopsAMixinThatNamesALongStringCountlessTimes() throws IOException {
		long start = System.nanoTime();
		assertEquals(Fence.TOO_LONG, renamed(selectors("m_1_ ".repeat(1600), 150_000), LIMIT));
		assertTrue(System.nanoTime() - start < Duration.ofSeconds(9).toNanos(), "the fence waited for work that didn't notice it");
		assertEquals(false, isStillAtWork());
	}

	/** Longer than any selector, it is no key of the refmap either without its spaces, which are not taken out. */
	@Test
	void aStringTooLongForASelectorIsNotReadEveryTime() throws IOException {
		assertEquals(null, renamed(selectors("m_1_ ".repeat(12_000), 150_000), Duration.ofSeconds(5)));
	}

	/** Each name has a place at every fourth letter where the suffix could start, and ends so that none of them does. */
	@Test
	void anAccessorsNameIsReadOnce() throws IOException {
		ClassWriter writer = mixin();
		for (int i = 0; i < 200; i++) {
			writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "getX" + i + "_$md".repeat(1000) + "\n", "()I", null, null)
					.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Accessor;", true).visitEnd();
		}
		// What keeps the jar from being refused for how well it is compressed.
		Random random = new Random(1);
		writer.visitField(Opcodes.ACC_STATIC, "noise", "Ljava/lang/String;", null,
				random.ints(30_000, 33, 127).collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString()).visitEnd();
		assertEquals(null, renamed(writer, Duration.ofSeconds(2)));
	}
}
