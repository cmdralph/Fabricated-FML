package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.patch.ClassPatcher;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.core.patch.Recipe;
import io.github.cmdralph.fabricatedfml.tools.games.PreparedGame;

/**
 * The build's programs on a small game of Forge's kind: patches in names the game doesn't run with, variables the two
 * games call differently and lambdas that only the inputs pair.
 */
class ForgeProgramsTest {
	private static final String GAME = "net/minecraft/class_1";
	private static final String SOURCE = """
			package net.minecraft;
			public class class_1 {
				public static int method_10(int base) {
			-		int a = base * 3;
			-		int b = a + base;
			+		int tripled = base * 3;
			+		int first = tripled + base;
			+		int summed = first + net.minecraftforge.Hook.add(first);
			-		java.util.function.IntSupplier supplier = () -> b + 1;
			+		java.util.function.IntSupplier supplier = () -> summed + 2;
			-		return supplier.getAsInt() * a - base * 7 + Math.abs(a - b) * 11;
			+		return supplier.getAsInt() * tripled - base * 7 + Math.abs(tripled - summed) * 11;
				}
			}
			""";
	/** The same, with an interface of Forge's on the class and a method of its own that asks the interface's. */
	private static final String EXTENDED = SOURCE.replace("public class class_1 {\n", """
			-public class class_1 {
			+public class class_1 implements net.minecraftforge.Extension {
			+	public int extra() { return net.minecraftforge.Extension.super.extra() + 1; }
			""");
	private static final String EXTENSION = """
			package net.minecraftforge;
			public interface Extension {
				default int extra() { return 40; }
			}
			""";
	private static final String HOOK = """
			package net.minecraftforge;
			public class Hook {
				public static int add(int a) { return 1000; }
			}
			""";

	@TempDir
	Path folder;

	/** Writes the inputs and runs members and hooks as the build does. */
	private Path run(String source, String patch) throws Exception {
		Fixtures fixtures = new Fixtures().add(GAME, source);
		Map<String, byte[]> vanilla = renamed(fixtures.vanilla(), "lambda$method_10$0", "method_1");
		Map<String, byte[]> patched = new Fixtures().add(GAME, source).add("net/minecraftforge/Hook", HOOK)
				.add("net/minecraftforge/Extension", EXTENSION).patched();
		Map<String, byte[]> forge = new TreeMap<>(patched);
		forge.remove(GAME + ".class");
		forge.put("META-INF/accesstransformer.cfg", new byte[0]);
		patched.keySet().removeIf(name -> name.startsWith("net/minecraftforge/"));

		Path game = jar("game.jar", vanilla);
		Path patches = folder.resolve("patches");
		Files.createDirectories(patches.resolve("net/minecraft"));
		Files.writeString(patches.resolve("net/minecraft/Thing.java.patch"), patch);
		Path names = Files.writeString(folder.resolve("names.txt"), "names 1\nc net/minecraft/Thing " + GAME + "\n");
		String lambdas = "{\"" + GAME + "\": {\"paired\": {\"lambda$method_10$0(I)I\": \"method_1(I)I\"}, \"plainOnly\": [], "
				+ "\"patchedOnly\": []}}";
		// As games writes it.
		patched = PreparedGame.prepare(vanilla, patched, SrgNames.parse(Files.readString(names)), lambdas);
		List<String> common = new ArrayList<>(List.of("--vanilla", game.toString(), "--server", game.toString(), "--patched",
				jar("patched.jar", patched).toString(), "--forge", jar("forge.jar", forge).toString(), "--names", names.toString(),
				"--patches", patches.toString(), "--minecraft", "1.20.1"));
		Path members = folder.resolve("members");
		program("members", common, "--out", members.toString());
		Path hooks = folder.resolve("hooks");
		program("hooks", common, "--out", hooks.toString(), "--members", members.resolve("members.json").toString());
		return hooks;
	}

	private static void program(String name, List<String> common, String... more) throws Exception {
		List<String> arguments = new ArrayList<>(List.of(name));
		arguments.addAll(common);
		arguments.addAll(List.of(more));
		Main.main(arguments.toArray(String[]::new));
	}

	@Test
	void theHooksCarryOnlyWhatForgeAddsAndRunAsForgesGame() throws Exception {
		Path hooks = run(SOURCE, Fixtures.patch(SOURCE));

		byte[] file = Files.readAllBytes(hooks.resolve("recipes/" + GAME + ".recipe"));
		ClassNode recipes = NestedClasses.node(file, 0);
		MethodNode method = method(recipes, "method_10");
		List<AbstractInsnNode> written = Recipe.code(method).stream()
				.filter(insn -> !(insn instanceof InvokeDynamicInsnNode dynamic && Recipe.isCopy(dynamic))).toList();
		assertEquals(List.of("add"), written.stream().filter(MethodInsnNode.class::isInstance).map(insn -> ((MethodInsnNode) insn).name)
				.toList());
		// The variables have other names in the two games, and the code around the hook is still the game's.
		assertTrue(written.size() < 10, "written: " + written.size());
		// The platform's lambda is the game's, under the name that mixins know it by.
		method(recipes, "method_1");

		ClassNode cooked = NestedClasses.node(Files.readAllBytes(folder.resolve("game/" + GAME + ".class")), ClassReader.EXPAND_FRAMES);
		assertEquals(Map.of(), new ClassPatcher(cooked).apply(ClassRecipes.read(file), one -> true));
		// summed = 4 * base + 1000, then (summed + 2) * 3 base - 7 base + |3 base - summed| * 11
		assertEquals((1020 + 2) * 15 - 35 + (1020 - 15) * 11, call(cooked, 5));
	}

	@Test
	void aPatchNamingWhatCantBeFoundStopsTheBuild() {
		IOException failure = assertThrows(IOException.class, () -> run(SOURCE, Fixtures.patch(SOURCE) + "+		m_999_();\n"));

		assertTrue(failure.getMessage().contains("m_999_"), failure.getMessage());
	}

	@Test
	void anAddedMethodMayCallWhatAnInterfaceOfForgesBrings() throws Exception {
		run(EXTENDED, Fixtures.patch(EXTENDED));

		String members = Files.readString(folder.resolve("members/members.json"));
		assertTrue(members.contains("extra()I"), members);
	}

	private static MethodNode method(ClassNode node, String name) {
		return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
	}

	/** The game's classes under {@code net/minecraft} with a lambda named as Intermediary does. */
	private Map<String, byte[]> renamed(Map<String, byte[]> files, String lambda, String name) throws IOException {
		Map<String, byte[]> renamed = new LinkedHashMap<>();
		SimpleRemapper remapper = new SimpleRemapper(Opcodes.ASM9, Map.of(GAME + "." + lambda + "(I)I", name));
		for (Map.Entry<String, byte[]> file : files.entrySet()) {
			ClassWriter writer = new ClassWriter(0);
			new ClassReader(file.getValue()).accept(new ClassRemapper(writer, remapper), 0);
			renamed.put(file.getKey(), writer.toByteArray());
			Path loose = folder.resolve("game/" + file.getKey());
			Files.createDirectories(loose.getParent());
			Files.write(loose, writer.toByteArray());
		}
		return renamed;
	}

	private Path jar(String name, Map<String, byte[]> files) throws IOException {
		Path jar = folder.resolve(name);
		try (OutputStream out = Files.newOutputStream(jar); JarOutputStream entries = new JarOutputStream(out, new java.util.jar.Manifest())) {
			for (Map.Entry<String, byte[]> file : files.entrySet()) {
				entries.putNextEntry(new JarEntry(file.getKey()));
				entries.write(file.getValue());
			}
		}
		return jar;
	}

	/** Loads the cooked class beside the platform's hook, which the JVM verifies, and calls it. */
	private Object call(ClassNode cooked, int argument) throws Exception {
		ClassWriter writer = new ClassWriter(0);
		cooked.accept(writer);
		Map<String, byte[]> classes = new TreeMap<>(Fixtures.compile(Map.of("net/minecraftforge/Hook", HOOK), Map.of()));
		classes.put(GAME + ".class", writer.toByteArray());
		ClassLoader loader = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
			@Override
			protected Class<?> findClass(String name) throws ClassNotFoundException {
				byte[] bytes = classes.get(name.replace('.', '/') + ".class");
				if (bytes == null) throw new ClassNotFoundException(name);
				return defineClass(name, bytes, 0, bytes.length);
			}
		};
		return loader.loadClass(GAME.replace('/', '.')).getMethod("method_10", int.class).invoke(null, argument);
	}
}
