package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;

class DefaultClashesTest {
	private static final int CLASS = Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT;
	private static final int INTERFACE = CLASS | Opcodes.ACC_INTERFACE;

	private final Map<String, byte[]> files = new HashMap<>();

	@Test
	void findsWhatTwoMixinsGiveOneClass() {
		game();
		add("g/Below", CLASS, "g/Model", List.of(), null, Opcodes.ACC_PUBLIC);
		assertEquals(List.of("g/Model#icon()V: a/Api, b/Api"), new DefaultClashes(files).find());
	}

	@Test
	void findsItInAnInterface() {
		game();
		add("g/Model", INTERFACE, "java/lang/Object", List.of(), null, Opcodes.ACC_PUBLIC);
		add("g/Below", CLASS, "java/lang/Object", List.of("g/Model"), null, Opcodes.ACC_PUBLIC);
		assertEquals(List.of("g/Model#icon()V: a/Api, b/Api"), new DefaultClashes(files).find());
	}

	@Test
	void aMethodOfTheClassSettlesIt() {
		game();
		add("g/Model", CLASS, "java/lang/Object", List.of(), null, Opcodes.ACC_PUBLIC, "icon");
		assertEquals(List.of(), new DefaultClashes(files).find());
		game();
		add("g/Above", CLASS, "java/lang/Object", List.of(), null, Opcodes.ACC_PUBLIC, "icon");
		add("g/Model", CLASS, "g/Above", List.of(), null, Opcodes.ACC_PUBLIC);
		assertEquals(List.of(), new DefaultClashes(files).find());
	}

	@Test
	void aMethodOfAMixinSettlesIt() {
		game();
		add("m/Ours", CLASS, "java/lang/Object", List.of(), "g/Model", Opcodes.ACC_PUBLIC, "icon");
		assertEquals(List.of(), new DefaultClashes(files).find());
	}

	@Test
	void aMethodThatTheRecipesGiveSettlesIt() {
		for (String folder : List.of(ClassRecipes.MEMBERS, ClassRecipes.HOOKS)) {
			game();
			add("g/Model", CLASS, "java/lang/Object", List.of(), null, Opcodes.ACC_PUBLIC, "icon");
			byte[] recipes = files.remove("g/Model.class");
			add("g/Model", CLASS, "java/lang/Object", List.of(), null, Opcodes.ACC_PUBLIC);
			files.put(folder + "g/Model" + ClassRecipes.SUFFIX, recipes);
			assertEquals(List.of(), new DefaultClashes(files).find(), folder);
		}
	}

	@Test
	void aPrivateOrStaticMethodOfTheRecipesSettlesNothing() {
		for (int access : List.of(Opcodes.ACC_PRIVATE, Opcodes.ACC_STATIC)) {
			game();
			add("g/Model", CLASS, "java/lang/Object", List.of(), null, access, "icon");
			byte[] recipes = files.remove("g/Model.class");
			add("g/Model", CLASS, "java/lang/Object", List.of(), null, Opcodes.ACC_PUBLIC);
			files.put(ClassRecipes.MEMBERS + "g/Model" + ClassRecipes.SUFFIX, recipes);
			assertEquals(List.of("g/Model#icon()V: a/Api, b/Api"), new DefaultClashes(files).find());
		}
	}

	@Test
	void oneThatExtendsTheOtherIsNoClash() {
		game();
		add("b/Api", INTERFACE, "java/lang/Object", List.of("a/Api"), null, Opcodes.ACC_PUBLIC, "icon");
		assertEquals(List.of(), new DefaultClashes(files).find());
	}

	@Test
	void anAbstractOneIsNoClash() {
		game();
		add("b/Api", INTERFACE, "java/lang/Object", List.of(), null, CLASS, "icon");
		assertEquals(List.of(), new DefaultClashes(files).find());
	}

	/** The game on the class path may lack what the tweaker adds, as it does where only the launch adds it. */
	@Test
	void anInterfaceThatTheTweakerAddsCounts() {
		game();
		files.remove("b/Mixin.class");
		assertEquals(List.of(), new DefaultClashes(files).find());
		files.put("fabricated-fml/runtime.classtweaker",
				"classTweaker\tv1\tintermediary\ninject-interface\tg/Model\tb/Api<Lg/Model;>\n".getBytes(StandardCharsets.UTF_8));
		assertEquals(List.of("g/Model#icon()V: a/Api, b/Api"), new DefaultClashes(files).find());
	}

	/** A class of the game that two mixins each give an interface with the same default method. */
	private void game() {
		files.clear();
		add("g/Model", CLASS, "java/lang/Object", List.of(), null, Opcodes.ACC_PUBLIC);
		add("a/Api", INTERFACE, "java/lang/Object", List.of(), null, Opcodes.ACC_PUBLIC, "icon");
		add("b/Api", INTERFACE, "java/lang/Object", List.of(), null, Opcodes.ACC_PUBLIC, "icon");
		add("a/Mixin", CLASS, "java/lang/Object", List.of("a/Api"), "g/Model", Opcodes.ACC_PUBLIC);
		add("b/Mixin", CLASS, "java/lang/Object", List.of("b/Api"), "g/Model", Opcodes.ACC_PUBLIC);
	}

	private void add(String name, int access, String superName, List<String> interfaces, String mixinInto, int methodAccess, String... methods) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, access, name, null, superName, interfaces.toArray(String[]::new));
		if (mixinInto != null) {
			var annotation = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
			var targets = annotation.visitArray("value");
			targets.visit(null, Type.getObjectType(mixinInto));
			targets.visitEnd();
			annotation.visitEnd();
		}
		for (String method : methods) {
			MethodVisitor code = writer.visitMethod(methodAccess, method, "()V", null, null);
			if ((methodAccess & Opcodes.ACC_ABSTRACT) == 0) {
				code.visitCode();
				code.visitInsn(Opcodes.RETURN);
				code.visitMaxs(0, 1);
			}
			code.visitEnd();
		}
		writer.visitEnd();
		files.put(name + ".class", writer.toByteArray());
	}
}
