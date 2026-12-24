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
		return points(method, MixinLevel.LATEST);
	}

	private static InjectionPoints points(String method, int level) {
		return new InjectionPoints(method(method), UnaryOperator.identity(), new Budget(), level);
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
	}

	private static List<AbstractInsnNode> sliced(int level, AnnotationNode at, Object... slice) {
		InjectionPoints points = points("tick()V", level);
		List<AbstractInsnNode> found = points.at(at, List.of(annotation(slice)));
		assertNull(points.refusal());
		return found;
	}

	@Test
	void aSliceWithoutTheStartItNamesStartsWithTheMethodAndOneWithoutItsEndStaysWhereItStarts() {
		AnnotationNode log = annotation("value", "INVOKE", "target", "log");
		AnnotationNode helper = annotation("value", "INVOKE", "target", "helper");
		AnnotationNode gone = annotation("value", "INVOKE", "target", "gone");
		assertEquals(2, sliced(MixinLevel.LATEST, log, "from", gone).size());
		assertEquals(0, sliced(MixinLevel.LATEST, log, "from", helper, "to", gone).size());
		assertEquals(1, sliced(MixinLevel.LATEST, helper, "from", helper, "to", gone).size());
		assertEquals(0, sliced(MixinLevel.LATEST, helper, "to", gone).size());
		assertNull(sliced(MixinLevel.LATEST, log, "to", annotation("value", "MIXINEXTRAS:EXPRESSION")));
	}

	@Test
	void aSliceCanEndRightBesideAnInstruction() {
		AnnotationNode log = annotation("value", "INVOKE", "target", "log");
		AnnotationNode tick = annotation("value", "CONSTANT", "args", List.of("stringValue=tick"));
		String[] after = {"Lshift;", "AFTER"};
		String[] before = {"Lshift;", "BEFORE"};
		assertEquals(0, sliced(MixinLevel.LATEST, log, "to", tick).size());
		assertEquals(1, sliced(MixinLevel.LATEST, log, "to",
				annotation("value", "CONSTANT", "args", List.of("stringValue=tick"), "shift", after)).size());
		assertEquals(1, sliced(MixinLevel.LATEST, log, "from", annotation("value", "INVOKE", "target", "log", "shift", after)).size());
		assertEquals(1, sliced(MixinLevel.LATEST, log, "to", annotation("value", "INVOKE:LAST", "target", "log", "shift", before)).size());
		assertEquals(1, sliced(MixinLevel.LATEST, tick, "from",
				annotation("value", "INVOKE", "target", "log", "ordinal", 0, "shift", before)).size());
		assertNull(sliced(MixinLevel.LATEST, log, "from", annotation("value", "HEAD", "shift", new String[] {"Lshift;", "BY"}, "by", 2)));
	}

	@Test
	void aShiftedPointForgetsWhichOneItTakesInOlderMixin() {
		AnnotationNode log = annotation("value", "INVOKE", "target", "log");
		AnnotationNode last = annotation("value", "INVOKE:LAST", "target", "log", "shift", new String[] {"Lshift;", "BEFORE"});
		assertEquals(1, sliced(MixinLevel.V0_16_5, log, "from", last).size());
		assertEquals(2, sliced(MixinLevel.V0_10_0, log, "from", last).size());
	}

	@Test
	void anOldMixinLooksForVariablesOutsideTheSlice() {
		AnnotationNode load = annotation("value", "LOAD");
		AnnotationNode call = annotation("value", "INVOKE", "target", "log");
		AnnotationNode gone = annotation("value", "INVOKE", "target", "gone");
		assertEquals(List.of(), sliced(MixinLevel.V0_10_0, load, "from", call, "to", gone));
		assertNull(sliced(MixinLevel.OLDEST, load, "from", call, "to", gone));
	}

	private static String refused(AnnotationNode at, Object... slice) {
		InjectionPoints points = points("tick()V");
		assertNull(points.at(at, List.of(annotation(slice))));
		return points.refusal();
	}

	@Test
	void tellsWhereMixinStopsOverAPoint() {
		AnnotationNode log = annotation("value", "INVOKE", "target", "log");
		assertEquals("a slice ends before it starts", refused(log, "from", log, "to", annotation("value", "INVOKE", "target", "helper")));
		assertEquals("a slice can't end at all of several instructions", refused(log, "from", annotation("value", "INVOKE:ALL", "target", "log")));
		assertEquals("the end of a slice has to match one instruction but matches 2",
				refused(log, "to", annotation("value", "INVOKE:ONE", "target", "log")));
		assertEquals("the end of a slice has to match one instruction but matches 0",
				refused(log, "to", annotation("value", "INVOKE:ONE", "target", "gone")));
		assertEquals("an injection point has to match one instruction but matches 2",
				refused(annotation("value", "INVOKE:ONE", "target", "log")));
	}

	@Test
	void countsBeforeItTakesTheFirstOrTheLast() {
		List<AbstractInsnNode> both = found("tick()V", "value", "INVOKE", "target", "log");
		assertEquals(both.subList(0, 1), found("tick()V", "value", "INVOKE:LAST", "target", "log", "ordinal", 0));
		assertEquals(both.subList(1, 2), found("tick()V", "value", "INVOKE:FIRST", "target", "log", "ordinal", 1));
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
