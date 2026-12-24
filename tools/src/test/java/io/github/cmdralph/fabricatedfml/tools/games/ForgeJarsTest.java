package io.github.cmdralph.fabricatedfml.tools.games;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.forge.Side;
import io.github.cmdralph.fabricatedfml.core.names.Names;
import io.github.cmdralph.fabricatedfml.tools.Jars;

/** Renaming the game's record components, and Forge's jars with the names of the game and the changes of Forge's plugins. */
class ForgeJarsTest {
	private static final Names NAMES = Names.parse("names 1\nc net/minecraft/Block net/minecraft/class_1\nm f_1_ comp_1\n");

	@TempDir
	Path folder;

	private static ClassNode tree(byte[] data) {
		ClassNode type = new ClassNode();
		new ClassReader(data).accept(type, 0);
		return type;
	}

	/** A class of Forge's that calls the game. */
	private static byte[] caller() {
		return Built.type("net/minecraftforge/Caller", "java/lang/Object",
				writer -> writer.visitField(Opcodes.ACC_PUBLIC, "block", "Lnet/minecraft/Block;", null, null).visitEnd());
	}

	private static byte[] listener(int access) {
		return Built.type("net/minecraftforge/Listener", "java/lang/Object", writer -> {
			var method = writer.visitMethod(access, "on", "()V", null, null);
			method.visitAnnotation("Lnet/minecraftforge/eventbus/api/SubscribeEvent;", true).visitEnd();
			method.visitCode();
			method.visitInsn(Opcodes.RETURN);
			method.visitMaxs(0, 1);
			method.visitEnd();
		});
	}

	@Test
	void onlyAJarThatNamesTheGameOrIsChangedIsWrittenOncePerSide() throws IOException {
		List<Path> jars = List.of(
				Built.jar(folder.resolve("universal.jar"), Built.files("net/minecraftforge/Caller.class", caller(),
						"META-INF/accesstransformer.cfg", "public net.minecraft.Block f_1_ # one\n")),
				Built.jar(folder.resolve("bus.jar"), Built.files("net/minecraftforge/Listener.class", listener(0))),
				Built.jar(folder.resolve("spi.jar"), Built.files("net/minecraftforge/Plain.class", Built.type("net/minecraftforge/Plain"))));
		Map<Side, Map<String, byte[]>> written = ForgeJars.write(jars, NAMES, new Hierarchy(), Map.of(), folder.resolve("out"));

		for (Side side : Side.values()) {
			assertEquals(Set.of("net/minecraftforge/Caller.class", "net/minecraftforge/Listener.class"), written.get(side).keySet());
			Path out = folder.resolve("out").resolve(side.name().toLowerCase(Locale.ROOT));
			Map<String, byte[]> universal = Jars.read(List.of(out.resolve("universal.jar")));
			assertEquals("Lnet/minecraft/class_1;", tree(universal.get("net/minecraftforge/Caller.class")).fields.get(0).desc);
			assertEquals("public net.minecraft.class_1 comp_1 # one\n", new String(universal.get("META-INF/accesstransformer.cfg")));
			assertEquals(Opcodes.ACC_PUBLIC, tree(Jars.read(List.of(out.resolve("bus.jar"))).get("net/minecraftforge/Listener.class")).methods.get(0).access);
			assertFalse(Files.exists(out.resolve("spi.jar")));
		}
		try (var left = Files.list(folder.resolve("out"))) {
			assertTrue(left.allMatch(Files::isDirectory));
		}
	}

	/** The mod is one jar for both sides, so it can carry one of each of Forge's jars. */
	@Test
	void aJarThatComesOutOtherwiseForTheTwoSidesStopsTheBuild() throws IOException {
		byte[] marked = Built.type("cpw/Marked", "java/lang/Object", writer -> {
			var method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "draw", "()V", null, null);
			var mark = method.visitAnnotation("Lnet/minecraftforge/api/distmarker/OnlyIn;", true);
			mark.visitEnum("value", "Lnet/minecraftforge/api/distmarker/Dist;", "CLIENT");
			mark.visitEnd();
			method.visitEnd();
		});
		List<Path> jars = List.of(Built.jar(folder.resolve("spi.jar"), Built.files("cpw/Marked.class", marked)));

		GameException failure = assertThrows(GameException.class,
				() -> ForgeJars.write(jars, NAMES, new Hierarchy(), Map.of(), folder.resolve("out")));

		assertTrue(failure.getMessage().contains("spi.jar"), failure.getMessage());
	}

	@Test
	void aClassOfForgesThatItsOwnPassesRefuseStopsTheBuild() throws IOException {
		List<Path> jars = List.of(Built.jar(folder.resolve("bus.jar"),
				Built.files("net/minecraftforge/Listener.class", listener(Opcodes.ACC_PRIVATE))));
		assertThrows(GameException.class, () -> ForgeJars.write(jars, NAMES, new Hierarchy(), Map.of(), folder.resolve("out")));
	}

	@Test
	void aJarThatCannotBeWholeStopsTheBuild() throws IOException {
		Path broken = Built.jar(folder.resolve("broken.jar"), Built.files("a/A.class", "not a class"));
		assertThrows(GameException.class, () -> Jarred.rename(broken, folder.resolve("out.jar"), NAMES, new Hierarchy(), List.of()));
		Path noJar = Files.writeString(folder.resolve("no.jar"), "text");
		assertThrows(GameException.class, () -> Jarred.rename(noJar, folder.resolve("out.jar"), NAMES, new Hierarchy(), List.of()));
		assertThrows(GameException.class, () -> new Hierarchy().add(Built.files("a/A.class", "not a class")));
	}

	@Test
	void recordComponentsAreNamedAsTheirFieldsAre() {
		byte[] record = Built.type("a/Pair", "java/lang/Record", writer -> writer.visitRecordComponent("f_1_", "I", null).visitEnd());
		byte[] other = Built.type("a/Other");
		Map<String, byte[]> files = Built.files("a/Pair.class", record, "a/Other.class", other, "a/data.json", "{}");
		Jarred.renameComponents(files, NAMES, new Hierarchy());
		assertEquals("comp_1", tree(files.get("a/Pair.class")).recordComponents.get(0).name);
		assertTrue(other == files.get("a/Other.class"));
	}
}
