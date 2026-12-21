package io.github.cmdralph.fabricatedfml.core.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** What each kind of point picks in a compiled method. */
class InjectionPointsTest {
	private static ClassNode thing;

	@BeforeAll
	static void compile() {
		thing = new ClassNode();
		new ClassReader(MixinFixture.of().bytes(MixinFixture.THING)).accept(thing, ClassReader.SKIP_FRAMES);
	}

	private static MethodNode method(String nameAndDesc) {
		return thing.methods.stream().filter(method -> (method.name + method.desc).equals(nameAndDesc)).findFirst().orElseThrow();
	}

	private static InjectionPoints points(String method) {
		return new InjectionPoints(method(method), UnaryOperator.identity(), new Budget());
	}

	private static AnnotationNode annotation(Object... values) {
		AnnotationNode annotation = new AnnotationNode("Lannotation;");
		annotation.values = new ArrayList<>(Arrays.asList(values));
		return annotation;
	}

	private static int count(String method, Object... at) {
		return points(method).at(annotation(at), List.of()).size();
	}

	private static List<AbstractInsnNode> found(String method, Object... at) {
		return points(method).at(annotation(at), List.of());
	}

	@Test
	void headReturnAndTail() {
		assertEquals(1, count("size()I", "value", "HEAD"));
		assertEquals(2, count("size()I", "value", "RETURN"));
		assertEquals(1, count("size()I", "value", "RETURN", "ordinal", 1));
		assertEquals(0, count("size()I", "value", "RETURN", "ordinal", 2));
		assertEquals(found("size()I", "value", "RETURN", "ordinal", 1), found("size()I", "value", "TAIL"));
	}

	@Test
	void callsByOwnerNameAndDescriptor() {
		assertEquals(2, count("tick()V", "value", "INVOKE", "target", "Lgame/Thing;log(Ljava/lang/String;)V"));
		assertEquals(2, count("tick()V", "value", "INVOKE_ASSIGN", "target", "log"));
		assertEquals(1, count("tick()V", "value", "INVOKE", "target", "log", "ordinal", 1));
		assertEquals(1, count("tick()V", "value", "INVOKE:ONE", "target", "helper"));
		assertEquals(1, count("tick()V", "value", "INVOKE:LAST", "target", "log"));
		assertEquals(0, count("tick()V", "value", "INVOKE", "target", "Lgame/Base;log(Ljava/lang/String;)V"));
		assertEquals(0, count("tick()V", "value", "INVOKE", "target", "log(I)V"));
		assertNull(found("tick()V", "value", "INVOKE"));
		assertNull(found("tick()V", "value", "INVOKE:ONE", "target", "log"));
		assertNull(found("tick()V", "value", "INVOKE", "target", "@Desc"));
	}

	@Test
	void callsAfterAString() {
		String log = "Lgame/Thing;log(Ljava/lang/String;)V";
		assertEquals(1, count("tick()V", "value", "INVOKE_STRING", "target", log, "args", List.of("ldc=tock")));
		assertEquals(0, count("tick()V", "value", "INVOKE_STRING", "target", log, "args", List.of("ldc=clack")));
		assertNull(found("tick()V", "value", "INVOKE_STRING", "target", log));
	}

	@Test
	void fieldsByOpcode() {
		assertEquals(1, count("tick()V", "value", "FIELD", "target", "Lgame/Thing;count:I"));
		assertEquals(1, count("tick()V", "value", "FIELD", "target", "count", "opcode", Opcodes.GETFIELD));
		assertEquals(0, count("tick()V", "value", "FIELD", "target", "count", "opcode", Opcodes.PUTFIELD));
		assertEquals(0, count("tick()V", "value", "FIELD", "target", "count:J"));
		assertNull(found("tick()V", "value", "FIELD", "target", "count", "args", List.of("array=length")));
		assertNull(found("tick()V", "value", "FIELD"));
	}

	@Test
	void constructionsByClassOrConstructor() {
		assertEquals(1, count("stir()V", "value", "NEW", "target", "java/lang/StringBuilder"));
		assertEquals(1, count("stir()V", "value", "NEW", "target", "Ljava/lang/StringBuilder;"));
		assertEquals(1, count("stir()V", "value", "NEW", "args", List.of("class=java.lang.StringBuilder")));
		assertEquals(1, count("stir()V", "value", "NEW", "target", "(Ljava/lang/String;)Ljava/lang/StringBuilder;"));
		assertEquals(0, count("stir()V", "value", "NEW", "target", "(I)Ljava/lang/StringBuilder;"));
		assertEquals(0, count("stir()V", "value", "NEW", "target", "java/lang/Object"));
		assertNull(found("stir()V", "value", "NEW"));
	}

	@Test
	void constantsFromArgumentsAndFromConstantAnnotations() {
		assertEquals(1, count("stir()V", "value", "CONSTANT", "args", List.of("longValue=3000")));
		assertEquals(1, count("stir()V", "value", "CONSTANT", "args", List.of("floatValue=1.5")));
		assertEquals(0, count("stir()V", "value", "CONSTANT", "args", List.of("doubleValue=1.5")));
		assertEquals(1, count("tick()V", "value", "CONSTANT", "args", List.of("stringValue=tick")));
		assertEquals(0, count("tick()V", "value", "CONSTANT", "args", List.of("nullValue=true")));
		assertNull(found("tick()V", "value", "CONSTANT"));
		assertNull(found("tick()V", "value", "CONSTANT", "args", List.of("intValue=five")));
		assertEquals(2, count("size()I", "value", "CONSTANT", "args", List.of("intValue=5", "log=true")));
		InjectionPoints stir = points("stir()V");
		assertEquals(1, stir.constant(annotation("intValue", 2), List.of()).size());
		assertEquals(0, stir.constant(annotation("intValue", 9), List.of()).size());
		assertEquals(0, stir.constant(annotation("intValue", 2, "ordinal", 1), List.of()).size());
		assertEquals(1, stir.constant(annotation("stringValue", "x"), List.of()).size());
		assertEquals(0, stir.constant(annotation("classValue", Type.getObjectType("game/Thing")), List.of()).size());
		assertNull(stir.constant(annotation(), List.of()));
	}

	@Test
	void jumpsAndVariables() {
		assertEquals(1, count("size()I", "value", "JUMP"));
		assertEquals(0, count("size()I", "value", "JUMP", "opcode", Opcodes.GOTO));
		assertEquals(0, count("log(Ljava/lang/String;)V", "value", "LOAD"));
		assertEquals(0, count("tick()V", "value", "STORE"));
		assertNull(found("helper(I)V", "value", "STORE"));
		assertNull(found("helper(I)V", "value", "LOAD"));
	}

	@Test
	void pointsOfOtherKindsAreNotJudged() {
		assertNull(found("tick()V", "value", "MIXINEXTRAS:EXPRESSION"));
		assertNull(found("tick()V", "value", "com.example.Point"));
	}

	@Test
	void slicesBoundThePoints() {
		AnnotationNode helper = annotation("value", "INVOKE", "target", "helper");
		AnnotationNode tock = annotation("value", "CONSTANT", "args", List.of("stringValue=tock"));
		AnnotationNode at = annotation("value", "INVOKE", "target", "log");
		assertEquals(1, points("tick()V").at(at, List.of(annotation("from", tock))).size());
		assertEquals(1, points("tick()V").at(at, List.of(annotation("from", helper, "to", tock))).size());
		assertEquals(0, points("tick()V").at(at, List.of(annotation("to", helper))).size());
		// Only the slice an @At names bounds it.
		assertEquals(2, points("tick()V").at(at, List.of(annotation("id", "other", "from", tock))).size());
		assertEquals(1, points("tick()V")
				.at(annotation("value", "INVOKE", "target", "log", "slice", "s"), List.of(annotation("id", "s", "from", tock))).size());
		// A slice whose end isn't found, or that runs backwards, leaves it open.
		assertNull(points("tick()V").at(at, List.of(annotation("from", annotation("value", "INVOKE", "target", "gone")))));
		assertNull(points("tick()V").at(at, List.of(annotation("from", tock, "to", helper))));
	}

	@Test
	void tellsWhatComesBeforeTheConstructorOneDelegatesTo() {
		InjectionPoints constructor = points("<init>()V");
		List<AbstractInsnNode> head = constructor.at(annotation("value", "HEAD"), List.of());
		List<AbstractInsnNode> tail = constructor.at(annotation("value", "TAIL"), List.of());
		assertTrue(constructor.beforeDelegate(head.get(0)));
		assertFalse(constructor.beforeDelegate(tail.get(0)));
	}
}
