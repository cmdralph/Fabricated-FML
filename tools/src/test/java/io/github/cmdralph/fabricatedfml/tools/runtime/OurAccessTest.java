package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;

class OurAccessTest {
	/** {@code g/A} gets these; {@code g/B} extends it. */
	private static final Map<String, Integer> ADDED = Map.of("secret:I", Opcodes.ACC_PRIVATE, "near:I", 0, "open:I", Opcodes.ACC_PUBLIC,
			"fixed:I", Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "quiet()V", Opcodes.ACC_PRIVATE, "alone()V",
			Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "kin()V", Opcodes.ACC_PROTECTED);

	private final Map<String, byte[]> ours = new HashMap<>();
	private final Map<String, byte[]> game = new HashMap<>();
	private Map<String, Object> listing;

	@BeforeEach
	void games() {
		ClassWriter recipes = type("g/A", "java/lang/Object", null);
		ADDED.forEach((member, access) -> {
			if (member.contains("(")) {
				recipes.visitMethod(access, member.substring(0, member.indexOf('(')), "()V", null, null).visitEnd();
			} else {
				recipes.visitField(access, member.substring(0, member.indexOf(':')), "I", null, null).visitEnd();
			}
		});
		// A recipe for a method the game has adds no member.
		recipes.visitMethod(Opcodes.ACC_PRIVATE, "old", "()V", null, null).visitEnd();
		ours.put(ClassRecipes.MEMBERS + "g/A" + ClassRecipes.SUFFIX, recipes.toByteArray());
		ClassWriter a = type("g/A", "java/lang/Object", null);
		a.visitMethod(Opcodes.ACC_PRIVATE, "old", "()V", null, null).visitEnd();
		game.put("g/A.class", a.toByteArray());
		game.put("g/B.class", type("g/B", "g/A", null).toByteArray());
		ClassWriter own = type("g/Own", "g/A", null);
		own.visitField(0, "secret", "I", null, null).visitEnd();
		game.put("g/Own.class", own.toByteArray());
		listing = Map.of("left-out", List.of(), "classes", List.of(Map.of("target", "g/A",
				"fields", ADDED.keySet().stream().filter(member -> !member.contains("(")).map(member -> "g/A#" + member).toList(),
				"methods", ADDED.keySet().stream().filter(member -> member.contains("(")).map(member -> "g/A#" + member).toList(),
				"constructors", List.of())));
	}

	private static ClassWriter type(String name, String parent, String mixinInto) {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, parent, null);
		if (mixinInto != null) {
			var annotation = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
			var targets = annotation.visitArray("value");
			targets.visit(null, Type.getObjectType(mixinInto));
			targets.visitEnd();
			annotation.visit("priority", 1000);
			annotation.visitEnd();
		}
		return writer;
	}

	/** A class of ours with one method that uses each member once. */
	private void use(String name, String mixinInto, String method, int opcode, String... members) {
		ClassWriter writer = type(name, "java/lang/Object", mixinInto);
		MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC, method, "()V", null, null);
		code.visitCode();
		for (String member : members) {
			String owner = member.substring(0, member.indexOf('#'));
			String rest = member.substring(member.indexOf('#') + 1);
			if (rest.contains("(")) code.visitMethodInsn(opcode, owner, rest.substring(0, rest.indexOf('(')), "()V", false);
			else code.visitFieldInsn(opcode, owner, rest.substring(0, rest.indexOf(':')), "I");
		}
		code.visitInsn(Opcodes.RETURN);
		code.visitMaxs(2, 1);
		code.visitEnd();
		writer.visitEnd();
		ours.put(name + ".class", writer.toByteArray());
	}

	private List<String> lines() {
		return OurAccess.lines(listing, ours, game).stream().map(line -> line.replace('\t', ' ')).toList();
	}

	@Test
	void opensWhatIsUsedFromOutsideItsClass() {
		use("m/Plain", null, "run", Opcodes.GETFIELD, "g/A#secret:I", "g/B#near:I", "g/A#open:I", "g/A#fixed:I");
		use("m/Caller", null, "run", Opcodes.INVOKEVIRTUAL, "g/B#quiet()V", "g/A#kin()V", "g/A#alone()V");
		assertEquals(List.of("accessible field g/A near I", "accessible field g/A secret I", "accessible method g/A alone ()V",
				"accessible method g/A kin ()V", "accessible method g/A quiet ()V", "extendable method g/A quiet ()V"), lines());
	}

	@Test
	void leavesWhatIsReachedAsItIs() {
		use("g/Neighbour", null, "run", Opcodes.GETFIELD, "g/A#near:I", "g/A#open:I");
		use("m/Mixin", "g/A", "run", Opcodes.GETFIELD, "g/A#secret:I", "m/Mixin#near:I");
		assertEquals(List.of(), lines());
	}

	@Test
	void aMixinsCodeCountsAsItsTargets() {
		use("m/Mixin", "g/B", "run", Opcodes.GETFIELD, "m/Mixin#secret:I");
		assertEquals(List.of("accessible field g/A secret I"), lines());
	}

	@Test
	void letsFinalFieldsBeWrittenOutsideTheirConstructors() {
		use("m/Plain", null, "run", Opcodes.PUTFIELD, "g/A#fixed:I");
		assertEquals(List.of("mutable field g/A fixed I"), lines());
		ours.remove("m/Plain.class");
		use("m/Mixin", "g/A", "set", Opcodes.PUTFIELD, "m/Mixin#fixed:I");
		assertEquals(List.of("mutable field g/A fixed I"), lines());
		ours.remove("m/Mixin.class");
		use("m/Mixin", "g/A", "<init>", Opcodes.PUTFIELD, "m/Mixin#fixed:I");
		assertEquals(List.of(), lines(), "it is merged into the target's constructor");
	}

	@Test
	void opensMethodsNamedByHandles() {
		ClassWriter writer = type("m/Handles", "java/lang/Object", null);
		MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC, "run", "()V", null, null);
		code.visitCode();
		code.visitInvokeDynamicInsn("run", "()Ljava/lang/Runnable;", new Handle(Opcodes.H_INVOKESTATIC, "m/Factory", "make", "()V", false),
				new Handle(Opcodes.H_INVOKESTATIC, "g/A", "alone", "()V", false));
		code.visitEnd();
		writer.visitEnd();
		ours.put("m/Handles.class", writer.toByteArray());
		assertEquals(List.of("accessible method g/A alone ()V"), lines());
	}

	@Test
	void theGamesOwnMembersAreNotOurs() {
		use("m/Plain", null, "run", Opcodes.GETFIELD, "g/Own#secret:I", "g/Gone#secret:I");
		use("m/Caller", null, "run", Opcodes.INVOKEVIRTUAL, "g/A#old()V");
		use("net/minecraft/Generated", null, "run", Opcodes.GETFIELD, "g/A#secret:I");
		assertEquals(List.of(), lines());
	}
}
