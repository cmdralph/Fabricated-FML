package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

class ClassRenamerTest {
	private static final Names NAMES = Names.parse("""
			names 1
			c game/Side game/class_1
			c game/Supplier game/class_2
			m m_1_ method_1
			m m_2_ method_2
			o game/Supplier m_2_ (Lgame/Side;)V method_20
			o game/Side UP field_7
			""");

	private static ClassNode renamed(ClassWriter writer) {
		ClassNode node = new ClassNode();
		new ClassReader(new ClassRenamer(NAMES, type -> Map.of("mod/A", List.of("game/Side")).getOrDefault(type, List.of())).rename(writer.toByteArray())).accept(node, 0);
		return node;
	}

	private static ClassWriter type() {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "mod/A", "Lgame/Side;Ljava/util/function/Function<Lgame/Side;Lmod/B;>;", "game/Side",
				new String[] {"java/util/function/Function"});
		return writer;
	}

	@Test
	void declarationsAndTheirSignaturesAreRenamed() {
		ClassWriter writer = type();
		writer.visitField(0, "sides", "Ljava/util/List;", "Ljava/util/List<Lgame/Side;>;", null).visitEnd();
		writer.visitMethod(Opcodes.ACC_ABSTRACT, "m_1_", "(Lgame/Side;)Lmod/A;", null, null).visitEnd();
		ClassNode node = renamed(writer);
		assertEquals("game/class_1", node.superName);
		assertEquals("Lgame/class_1;Ljava/util/function/Function<Lgame/class_1;Lmod/B;>;", node.signature);
		assertEquals("Ljava/util/List<Lgame/class_1;>;", node.fields.get(0).signature);
		assertEquals("method_1(Lgame/class_1;)Lmod/A;", node.methods.get(0).name + node.methods.get(0).desc);
	}

	/** Compilers write these for any annotated parameter, seen at runtime or not. */
	@Test
	void aMethodWithAnnotatedParametersIsRenamedAndKeepsThem() {
		ClassWriter writer = type();
		MethodVisitor method = writer.visitMethod(0, "m_1_", "(Lgame/Side;I)V", null, null);
		method.visitParameterAnnotation(0, "Lmod/Seen;", true).visitEnd();
		method.visitParameterAnnotation(1, "Lmod/Unseen;", false).visitEnd();
		method.visitCode();
		method.visitInsn(Opcodes.RETURN);
		method.visitMaxs(0, 3);
		method.visitEnd();
		MethodNode renamed = renamed(writer).methods.get(0);
		assertEquals("method_1(Lgame/class_1;I)V", renamed.name + renamed.desc);
		assertEquals("Lmod/Seen;", renamed.visibleParameterAnnotations[0].get(0).desc);
		assertEquals("Lmod/Unseen;", renamed.invisibleParameterAnnotations[1].get(0).desc);
	}

	@Test
	void whatALambdaStandsForIsRenamed() {
		ClassWriter writer = type();
		MethodVisitor method = writer.visitMethod(0, "make", "()V", null, null);
		method.visitCode();
		Type called = Type.getMethodType("(Lgame/Side;)V");
		Handle metafactory = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory", "()V", false);
		method.visitInvokeDynamicInsn("m_2_", "()Lgame/Supplier;", metafactory, called, new Handle(Opcodes.H_INVOKEVIRTUAL, "mod/A", "m_1_", "()V", false), called);
		method.visitInvokeDynamicInsn("m_2_", "()Lgame/Supplier;", new Handle(Opcodes.H_INVOKESTATIC, "mod/Own", "make", "()V", false), called);
		method.visitMaxs(1, 1);
		method.visitEnd();
		ClassNode node = renamed(writer);
		InvokeDynamicInsnNode lambda = (InvokeDynamicInsnNode) node.methods.get(0).instructions.get(0);
		assertEquals("method_20()Lgame/class_2;", lambda.name + lambda.desc);
		assertEquals("(Lgame/class_1;)V", ((Type) lambda.bsmArgs[0]).getDescriptor());
		assertEquals("method_1", ((Handle) lambda.bsmArgs[1]).getName());
		assertEquals("m_2_", ((InvokeDynamicInsnNode) node.methods.get(0).instructions.get(1)).name);
	}

	@Test
	void aShadowsPrefixStaysAndAKeptStringIsWrittenAsItIs() {
		ClassWriter writer = type();
		writer.visitMethod(Opcodes.ACC_ABSTRACT, "shadow$m_1_", "()V", null, null).visitEnd();
		ClassNode node = new ClassNode();
		new ClassReader(writer.toByteArray()).accept(node, 0);
		AnnotationNode annotation = new AnnotationNode("Lmod/Note;");
		annotation.values = new ArrayList<>(List.of("value", new ClassRenamer.Kept("m_1_"), "other", "m_1_"));
		node.visibleAnnotations = new ArrayList<>(List.of(annotation));
		ClassWriter renamed = new ClassWriter(0);
		node.accept(new ClassRenamer(NAMES, type -> List.of(), (owner, name, descriptor) -> name.startsWith("shadow$") ? "shadow$" : "").renaming(renamed, doubt -> {
		}));
		ClassNode written = new ClassNode();
		new ClassReader(renamed.toByteArray()).accept(written, 0);
		assertEquals("shadow$method_1", written.methods.get(0).name);
		assertEquals(List.of("value", "m_1_", "other", "method_1"), written.visibleAnnotations.get(0).values);
	}

	@Test
	void namesInStringsAreRenamedAndOtherTextIsNot() {
		ClassWriter writer = type();
		MethodVisitor method = writer.visitMethod(0, "say", "()V", null, null);
		method.visitCode();
		List<String> texts = List.of("m_1_", "game.Side", "game/Side", "(ILgame/Side;)[Lgame/Side;", "[Lgame/Side;", "m_1_ is it", "a game.Side", "UP", "m_9_", "",
				"m_1_(Lgame/Side;)V", "m_1_(game.Side)", "m_9_()V", "run(Lgame/Side;)V");
		texts.forEach(method::visitLdcInsn);
		method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "[Lgame/Side;", "clone", "()Ljava/lang/Object;", false);
		method.visitMaxs(1, 1);
		method.visitEnd();
		ClassNode node = renamed(writer);
		List<Object> found = IntStream.range(0, texts.size()).mapToObj(i -> ((LdcInsnNode) node.methods.get(0).instructions.get(i)).cst).toList();
		assertEquals(List.of("method_1", "game.class_1", "game/class_1", "(ILgame/class_1;)[Lgame/class_1;", "[Lgame/class_1;", "m_1_ is it", "a game.Side", "UP", "m_9_", "",
				"method_1(Lgame/class_1;)V", "m_1_(game.Side)", "m_9_()V", "run(Lgame/class_1;)V"), found);
		assertEquals("[Lgame/class_1;", ((MethodInsnNode) node.methods.get(0).instructions.get(texts.size())).owner);
	}
}
