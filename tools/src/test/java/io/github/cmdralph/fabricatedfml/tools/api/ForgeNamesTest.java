package io.github.cmdralph.fabricatedfml.tools.api;

import static io.github.cmdralph.fabricatedfml.tools.api.ApiCheckTest.assertContains;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * An obfuscated game of a class {@code a}, a subclass {@code b}, an inner class {@code a$a} and an interface {@code c},
 * with the three mapping files of 1.20.1 in their real formats, and a Forge that uses it by Forge's names.
 */
class ForgeNamesTest {
	private static final String THING = "net/minecraft/world/Thing";
	private static final String SPECIAL = "net/minecraft/world/Special";
	private static final String PART = THING + "$Part";
	private static final String TICKS = "net/minecraft/world/Ticks";
	private static final String FORGE = "net/minecraftforge/Hooks";
	private static final String FORGE_THING = "net/minecraftforge/ForgeThing";

	@TempDir
	Path dir;

	private Path game;
	private Path api;
	private Path tsrg;
	private Path classNames;
	private Path intermediary;

	@BeforeEach
	void inputs() throws IOException {
		game = new Jar()
				.add(Jar.type("a")
						.field(Opcodes.ACC_PUBLIC, "a", "I")
						.field(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "b", "La;")
						.method(Opcodes.ACC_PUBLIC, "a", "(La$a;)V"))
				.add(Jar.type("b", "a", "c").field(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "c", "La;").method(Opcodes.ACC_PUBLIC, "a", "(La$a;)V").method(Opcodes.ACC_PUBLIC, "a", "()V"))
				.add(Jar.type("a$a").field(Opcodes.ACC_PUBLIC, "a", "La;"))
				.add(Jar.contract("c").method(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "a", "()V"))
				.write(dir.resolve("game.jar"));
		classNames = Files.writeString(dir.resolve("client.txt"), """
				# names
				net.minecraft.world.Thing -> a:
				    int count -> a
				net.minecraft.world.Special -> b:
				net.minecraft.world.Thing$Part -> a$a:
				net.minecraft.world.Ticks -> c:
				""");
		tsrg = Files.writeString(dir.resolve("joined.tsrg"), """
				tsrg2 obf srg id
				a net/minecraft/src/C_1_ 1
				\ta f_1_ 1
				\tb RED 2
				\ta (La$a;)V m_3_ 3
				\t\tstatic
				\t\t0 o p_1_ 1
				b net/minecraft/src/C_2_ 2
				\ta (La$a;)V m_3_ 3
				\ta ()V m_5_ 5
				\tc RED 7
				a$a net/minecraft/src/C_1_$C_3_ 4
				\ta f_4_ 4
				c net/minecraft/src/C_4_ 6
				\ta ()V m_5_ 5
				""");
		intermediary = tiny("""
				v1\tofficial\tintermediary
				CLASS\ta\tnet/minecraft/class_1
				CLASS\tb\tnet/minecraft/class_2
				CLASS\ta$a\tnet/minecraft/class_1$class_3
				CLASS\tc\tnet/minecraft/class_4
				FIELD\ta\tI\ta\tfield_1
				FIELD\ta\tLa;\tb\tfield_2
				METHOD\ta\t(La$a;)V\ta\tmethod_3
				FIELD\ta$a\tLa;\ta\tfield_4
				METHOD\tc\t()V\ta\tmethod_5
				""");
		api = new Jar()
				.add(Jar.type(FORGE_THING, SPECIAL)
						.method(Opcodes.ACC_PUBLIC, "m_3_", "(L" + PART + ";)V")
						.method(Opcodes.ACC_PUBLIC, "m_5_", "()V")
						.field(Opcodes.ACC_PUBLIC, "RED", "I"))
				.add(Jar.type(FORGE).code(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "use",
						"(L" + FORGE_THING + ";L" + PART + ";)V", code -> {
							code.visitVarInsn(Opcodes.ALOAD, 0);
							code.visitFieldInsn(Opcodes.GETFIELD, SPECIAL, "f_1_", "I");
							code.visitInsn(Opcodes.POP);
							code.visitFieldInsn(Opcodes.GETSTATIC, THING, "RED", "L" + THING + ";");
							code.visitInsn(Opcodes.POP);
							code.visitFieldInsn(Opcodes.GETSTATIC, SPECIAL, "RED", "L" + THING + ";");
							code.visitInsn(Opcodes.POP);
							code.visitFieldInsn(Opcodes.GETSTATIC, FORGE_THING, "RED", "I");
							code.visitInsn(Opcodes.POP);
							code.visitVarInsn(Opcodes.ALOAD, 0);
							code.visitVarInsn(Opcodes.ALOAD, 1);
							code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, FORGE_THING, "m_3_", "(L" + PART + ";)V", false);
							code.visitVarInsn(Opcodes.ALOAD, 1);
							code.visitFieldInsn(Opcodes.GETFIELD, PART, "f_4_", "L" + THING + ";");
							code.visitInsn(Opcodes.POP);
							code.visitInvokeDynamicInsn("m_5_", "()L" + TICKS + ";", metafactory(), Type.getMethodType("()V"),
									new Handle(Opcodes.H_INVOKESTATIC, FORGE, "tick", "()V", false), Type.getMethodType("()V"));
							code.visitInsn(Opcodes.POP);
						}).method(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "tick", "()V"))
				.write(dir.resolve("api.jar"));
	}

	private static Handle metafactory() {
		return new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
				"(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
						+ "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false);
	}

	private Path tiny(String table) throws IOException {
		return new Jar().file("mappings/mappings.tiny", table).write(dir.resolve("intermediary.jar"));
	}

	private String[] arguments(String... more) throws IOException {
		Path platform = new Jar().add(Jar.type("net/minecraftforge/fml/Loader")).write(dir.resolve("platform.jar"));
		Path libraries = new Jar().add(Jar.type("com/google/Library")).write(dir.resolve("libraries/library.jar")).getParent();
		List<String> arguments = new ArrayList<>(List.of("forge", "--game", game.toString(), "--libraries", libraries.toString(),
				"--api", api.toString(), "--platform", platform.toString(), "--obf-to-srg", tsrg.toString(),
				"--class-names", classNames.toString(), "--intermediary", intermediary.toString(), "--out", dir.resolve("out.json").toString()));
		arguments.addAll(List.of(more));
		return arguments.toArray(String[]::new);
	}

	private Map<String, Object> check(String... more) throws Exception {
		ApiCheck.run(new PrintStream(OutputStream.nullOutputStream()), arguments(more));
		return ApiCheckTest.read(dir.resolve("out.json"));
	}

	private static ClassNode node(Inputs inputs, String name) {
		ClassNode node = new ClassNode();
		new ClassReader(inputs.api().get(name)).accept(node, 0);
		return node;
	}

	@Test
	void renamesFieldsMethodsOverridesAndInnerClasses() throws Exception {
		Options options = Options.parse(arguments());
		Inputs inputs = ForgeNames.toIntermediary(Inputs.read(options), ForgeMappings.read(options.forge()));

		ClassNode thing = node(inputs, FORGE_THING);
		assertEquals("net/minecraft/class_2", thing.superName);
		// The override of a method that only the superclass is listed with, and of one that only an interface is.
		assertEquals(List.of("method_3(Lnet/minecraft/class_1$class_3;)V", "method_5()V"),
				thing.methods.stream().map(method -> method.name + method.desc).toList());
		assertEquals("RED", thing.fields.get(0).name);

		List<String> references = new ArrayList<>();
		MethodNode use = node(inputs, FORGE).methods.get(0);
		for (AbstractInsnNode instruction : use.instructions) {
			if (instruction instanceof FieldInsnNode field) references.add(field.owner + "." + field.name + ":" + field.desc);
			if (instruction instanceof MethodInsnNode call) references.add(call.owner + "." + call.name + call.desc);
			if (instruction instanceof InvokeDynamicInsnNode dynamic) references.add(dynamic.name + dynamic.desc);
		}
		assertEquals(List.of(
				"net/minecraft/class_2.field_1:I",
				"net/minecraft/class_1.field_2:Lnet/minecraft/class_1;",
				// The subclass's own field, which Intermediary does not rename, not the superclass's of the same name.
				"net/minecraft/class_2.RED:Lnet/minecraft/class_1;",
				// Forge's own field of the same name as the game's enum-like one.
				FORGE_THING + ".RED:I",
				FORGE_THING + ".method_3(Lnet/minecraft/class_1$class_3;)V",
				"net/minecraft/class_1$class_3.field_4:Lnet/minecraft/class_1;",
				"method_5()Lnet/minecraft/class_4;"), references);
	}

	@Test
	void aForgeThatFitsTheGameLinks() throws Exception {
		Map<String, Object> report = check();
		// The one real fault: Forge's RED is not static.
		assertEquals(List.of("INCOMPATIBLE_CLASS platform " + FORGE_THING + " RED:I 1"), ApiCheckTest.references(report));
		assertEquals("forge", report.get("platform"));
	}

	@Test
	void reportsAGapUnderBothNames() throws Exception {
		api = new Jar().add(Jar.type(FORGE).code(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "use", "(L" + PART + ";)V", code -> {
			code.visitVarInsn(Opcodes.ALOAD, 0);
			code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PART, "getData", "()V", false);
		})).write(dir.resolve("api.jar"));
		Map<String, Object> report = check();
		assertEquals(List.of("MISSING_METHOD game net/minecraft/class_1$class_3 getData()V 1"), ApiCheckTest.references(report));
		assertEquals(PART, ((Map<?, ?>) ((List<?>) report.get("references")).get(0)).get("forgeOwner"));

		Path additions = Files.writeString(dir.resolve("additions.json"), "{\"net/minecraft/class_1$class_3\": [\"getData()V\"]}");
		assertEquals(List.of(), ApiCheckTest.references(check("--additions", additions.toString())));
	}

	private String failure() throws Exception {
		return assertThrows(InputException.class, () -> check()).getMessage();
	}

	@Test
	void saysWhichMappingFileIsMissingOrBroken() throws Exception {
		Path good = classNames;
		classNames = Files.writeString(dir.resolve("broken.txt"), "nonsense\n");
		assertContains("broken.txt, line 1: not a class of a Mojang mappings file", failure());
		classNames = Files.writeString(dir.resolve("other.txt"), "net.minecraft.Other -> zz:\n");
		assertContains("name none of the game jars' classes", failure());
		classNames = dir.resolve("gone.txt");
		assertContains("No such file: " + classNames, failure());
		classNames = good;

		Path goodTsrg = tsrg;
		tsrg = Files.writeString(dir.resolve("broken.tsrg"), "tsrg2 left right\n");
		assertContains("Not a tsrg2 file from obf to srg names", failure());
		tsrg = Files.writeString(dir.resolve("short.tsrg"), "tsrg2 obf srg id\na b 1\n\ta\n");
		assertContains("short.tsrg, line 3: not a tsrg2 member", failure());
		tsrg = goodTsrg;

		intermediary = tiny("tiny\t2\t0\tofficial\tintermediary\n");
		assertContains("Not a tiny v1 table", failure());
		intermediary = tiny("v1\tofficial\tintermediary\nFIELD\ta\n");
		assertContains("line 2: not a line of a tiny v1 table", failure());
		intermediary = new Jar().file("other", "").write(dir.resolve("intermediary.jar"));
		assertContains("No mappings/mappings.tiny", failure());
	}

	@Test
	void forgeNeedsItsMappingFiles() {
		InputException failure = assertThrows(InputException.class,
				() -> Options.parse("forge", "--game", "g", "--libraries", "l", "--api", "a", "--platform", "p", "--out", "o"));
		assertContains("--obf-to-srg is missing", failure.getMessage());
	}
}
