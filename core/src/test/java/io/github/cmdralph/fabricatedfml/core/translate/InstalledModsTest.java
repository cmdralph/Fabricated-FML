package io.github.cmdralph.fabricatedfml.core.translate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.core.mixin.MixinLevel;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;

class InstalledModsTest {
	private static byte[] type(String name, boolean mixin) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
		if (mixin) {
			AnnotationVisitor marker = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
			AnnotationVisitor targets = marker.visitArray("targets");
			targets.visit(null, "game/Level");
			targets.visitEnd();
			marker.visitEnd();
			MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC, "added", "()V", null, null);
			code.visitCode();
			code.visitInsn(Opcodes.RETURN);
			code.visitMaxs(0, 1);
			code.visitEnd();
			writer.visitField(Opcodes.ACC_PUBLIC, "count", "I", null, null).visitEnd();
		}
		writer.visitEnd();
		return writer.toByteArray();
	}

	@Test
	void whatAMixinAddsAndATweakerInjectsIsThere() {
		Map<String, byte[]> files = Map.of("lib.mixins.json", "{\"package\": \"lib\", \"mixins\": [\"M\"]}".getBytes(StandardCharsets.UTF_8),
				"lib/M.class", type("lib/M", true), "lib.classtweaker", """
						classTweaker v1 official
						# a comment
						transitive-inject-interface  game/Level  lib/Extension # and another
						accessible method game/Level secret ()V
						no such line at all
						accessible
						""".getBytes(StandardCharsets.UTF_8));
		List<Installed> mods = List.of(new Installed("lib", List.of("lib.mixins.json", "gone.json"), "lib.classtweaker", files::get),
				new Installed("none", List.of(), null, name -> null),
				new Installed("lost", List.of(), "gone", name -> null));
		ClassIndex game = new ClassIndex(Map.of("game/Level", type("game/Level", false))::get);
		assertEquals(Map.of("game/Level", List.of("added()V", "count:I")), sorted(InstalledMods.additions(mods, game, false)));
		assertEquals("classTweaker\tv1\tofficial\naccessible\tmethod\tgame/Level\tsecret\t()V\ninject-interface\tgame/Level\tlib/Extension\n",
				InstalledMods.tweaks(mods).write("official"));
	}

	/** Fabric Loader hands its mods over in no set order, and what they add is written into the cache. */
	@Test
	void theOrderOfTheModsMakesNoDifference() {
		ClassIndex game = new ClassIndex(Map.of("game/Level", type("game/Level", false))::get);
		Map<String, List<String>> expected = Map.of("game/Level", List.of("a:I", "b:I", "shared:I"));
		assertEquals(expected, InstalledMods.additions(List.of(adding("a"), adding("b")), game, false));
		assertEquals(expected, InstalledMods.additions(List.of(adding("b"), adding("a")), game, false));
	}

	/** A mod whose one mixin adds this field and {@code shared} to the level. */
	private static Installed adding(String field) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, field + "/M", null, "java/lang/Object", null);
		AnnotationVisitor marker = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
		AnnotationVisitor targets = marker.visitArray("targets");
		targets.visit(null, "game/Level");
		targets.visitEnd();
		marker.visitEnd();
		writer.visitField(Opcodes.ACC_PUBLIC, field, "I", null, null).visitEnd();
		writer.visitField(Opcodes.ACC_PUBLIC, "shared", "I", null, null).visitEnd();
		writer.visitEnd();
		Map<String, byte[]> files = Map.of("m.json", ("{\"package\": \"" + field + "\", \"mixins\": [\"M\"]}").getBytes(StandardCharsets.UTF_8),
				field + "/M.class", writer.toByteArray());
		return new Installed("m", List.of("m.json"), null, files::get);
	}

	/** Of a jar with copies for newer versions of Java, Mixin is given those and not the files Fabric Loader reads. */
	@Test
	void theMixinsThatJavaGivesAreTheOnesThatAdd() {
		Installed read = adding("a");
		Installed mod = new Installed("m", read.mixinConfigs(), null, read.files(), MixinLevel.LATEST, adding("b").files());
		ClassIndex game = new ClassIndex(Map.of("game/Level", type("game/Level", false))::get);
		assertEquals(Map.of("game/Level", List.of("b:I", "shared:I")), InstalledMods.additions(List.of(mod), game, false));
	}

	private static Map<String, List<String>> sorted(Map<String, List<String>> additions) {
		additions.replaceAll((target, members) -> members.stream().sorted().toList());
		return additions;
	}
}
