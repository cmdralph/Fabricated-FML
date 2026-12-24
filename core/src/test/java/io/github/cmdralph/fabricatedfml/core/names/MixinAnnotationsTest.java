package io.github.cmdralph.fabricatedfml.core.names;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

class MixinAnnotationsTest {
	private static final Names NAMES = Names.parse("""
			names 1
			c game/Living game/class_1
			c game/Tag game/class_2
			c game/Side game/class_3
			m m_1_ method_1
			m m_2_ method_2
			m f_1_ field_1
			o game/Side UP field_7
			o game/Side add (I)V method_30
			""");
	private static final Names.Supertypes TYPES = type -> type.equals("mod/Mixin") ? List.of("game/Side") : List.of();
	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/";
	private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
	private static final String ACCESSOR = MIXIN + "gen/Accessor;";
	private static final String INVOKER = MIXIN + "gen/Invoker;";

	private static AnnotationNode annotation(String desc, Object... values) {
		AnnotationNode node = new AnnotationNode(desc);
		if (values.length > 0) node.values = new ArrayList<>(List.of(values));
		return node;
	}

	private static List<Object> list(Object... values) {
		return new ArrayList<>(List.of(values));
	}

	private static MethodNode method(String name, String desc, AnnotationNode... annotations) {
		MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, desc, null, null);
		method.visibleAnnotations = new ArrayList<>(List.of(annotations));
		return method;
	}

	/** The class with these methods, once renamed as a whole. */
	private static ClassNode renamed(Map<String, String> references, MethodNode... methods) {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "mod/Mixin", null, "java/lang/Object", null);
		node.invisibleAnnotations = new ArrayList<>(List.of(annotation(MIXIN + "Mixin;", "targets", list("game.Side", "game/Living", "mod.Other"))));
		node.methods.addAll(List.of(methods));
		MixinAnnotations.rename(node, NAMES, TYPES, references, doubt -> {
		});
		ClassWriter writer = new ClassWriter(0);
		node.accept(new ClassRenamer(NAMES, TYPES).renaming(writer, doubt -> {
		}));
		ClassNode written = new ClassNode();
		new ClassReader(writer.toByteArray()).accept(written, 0);
		return written;
	}

	private static Object value(AnnotationNode annotation, String name) {
		return MixinShape.value(annotation, name);
	}

	private static AnnotationNode first(ClassNode node, int method) {
		return node.methods.get(method).visibleAnnotations.get(0);
	}

	@Test
	void targetsAndTheSelectorsOfInjectorsAreRenamed() {
		AnnotationNode at = annotation("Lorg/spongepowered/asm/mixin/injection/At;", "value", "INVOKE", "target", "Lgame/Living;m_2_()V");
		AnnotationNode slice = annotation("Lorg/spongepowered/asm/mixin/injection/Slice;",
				"from", annotation("Lorg/spongepowered/asm/mixin/injection/At;", "value", "NEW", "args",
						list("class=game/Tag", "classValue=game/Tag", "stringValue=m_1_", "ldc=game.Tag", "array=get", "log")));
		ClassNode node = renamed(Map.of(), method("handle", "()V",
				annotation(INJECT, "method", list("m_1_", "add(I)V"), "at", list(at), "slice", list(slice), "remap", false, "id", "m_1_")),
				method("wrap", "()V", annotation("Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;", "method", list("m_2_"),
						"constant", list(annotation("Lorg/spongepowered/asm/mixin/injection/Constant;", "stringValue", "m_1_")))));
		assertEquals(List.of("game.class_3", "game/class_1", "mod.Other"), value(node.invisibleAnnotations.get(0), "targets"));
		AnnotationNode inject = first(node, 0);
		assertEquals(List.of("method_1", "method_30(I)V"), value(inject, "method"));
		assertEquals("m_1_", value(inject, "id"));
		assertEquals("Lgame/class_1;method_2()V", value((AnnotationNode) MixinShape.list(value(inject, "at")).get(0), "target"));
		AnnotationNode from = (AnnotationNode) value((AnnotationNode) MixinShape.list(value(inject, "slice")).get(0), "from");
		assertEquals("NEW", value(from, "value"));
		assertEquals(List.of("class=game/class_2", "classValue=game/class_2", "stringValue=method_1", "ldc=game.class_2", "array=get", "log"),
				value(from, "args"));
		assertEquals(List.of("method_2"), value(first(node, 1), "method"));
		assertEquals("method_1", value((AnnotationNode) MixinShape.list(value(first(node, 1), "constant")).get(0), "stringValue"));
	}

	@Test
	void theKeysOfTheRefmapStayAsTheyAreWritten() {
		Map<String, String> references = Map.of("m_1_", "Lgame/Side;m_1_()V", "Lgame/Tag;", "Lgame/Tag;", "game/Tag", "game/Tag", "f_1_", "f_1_:I");
		AnnotationNode at = annotation("Lorg/spongepowered/asm/mixin/injection/At;", "value", "NEW", "target", " Lgame/Tag; ",
				"args", list("class=game/Tag"));
		ClassNode node = renamed(references, method("handle", "()V", annotation(INJECT, "method", list("m_1_", "m_2_"), "at", list(at))),
				method("getF_1_", "()I", annotation(ACCESSOR, "value", "f_1_")));
		assertEquals(List.of("m_1_", "method_2"), value(first(node, 0), "method"));
		AnnotationNode written = (AnnotationNode) MixinShape.list(value(first(node, 0), "at")).get(0);
		assertEquals(" Lgame/Tag; ", value(written, "target"));
		assertEquals(List.of("class=game/Tag"), value(written, "args"));
		assertEquals("f_1_", value(first(node, 1), "value"));
	}

	@Test
	void accessorsAndInvokersSayTheNewNameOfTheirTarget() {
		ClassNode node = renamed(Map.of(),
				method("getUP", "()Lgame/Side;", annotation(ACCESSOR)),
				method("callAdd", "(I)V", annotation(INVOKER)),
				method("first", "()I", annotation(ACCESSOR, "value", "f_1_:I")),
				method("second", "(I)V", annotation(INVOKER, "value", "add")),
				method("getName", "()I", annotation(ACCESSOR)),
				method("newAdd", "(I)V", annotation(INVOKER)),
				method("callAdd_$md$1", "(I)V", annotation(INVOKER, "remap", false)),
				method("setUP", "(I)V", annotation(ACCESSOR, "value", "")),
				method("unnamed", "()I", annotation(ACCESSOR)));
		assertEquals("field_7", value(first(node, 0), "value"));
		assertEquals("method_30", value(first(node, 1), "value"));
		assertEquals("field_1:I", value(first(node, 2), "value"));
		assertEquals("method_30", value(first(node, 3), "value"));
		assertNull(value(first(node, 4), "value"));
		assertNull(value(first(node, 5), "value"));
		assertEquals("method_30", value(first(node, 6), "value"));
		assertEquals("field_7", value(first(node, 7), "value"));
		assertNull(first(node, 8).values);
	}

	@Test
	void anAccessorWhoseNameIsARefmapKeyStaysAsItIs() {
		ClassNode node = renamed(Map.of("UP", "UP:Lgame/Side;"), method("getUP", "()Lgame/Side;", annotation(ACCESSOR)));
		assertNull(first(node, 0).values);
	}

	@Test
	void theNamesOfDescAndDefinitionAndAliasesAreRenamed() {
		AnnotationNode desc = annotation("Lorg/spongepowered/asm/mixin/injection/Desc;", "value", "add", "owner", Type.getObjectType("game/Side"),
				"args", list(Type.INT_TYPE), "next", list(annotation("Lorg/spongepowered/asm/mixin/injection/Next;", "name", "f_1_", "ret", Type.INT_TYPE)));
		AnnotationNode definition = annotation("Lcom/llamalad7/mixinextras/expression/Definition;", "id", "m_1_",
				"method", list("Lgame/Living;m_1_()V"), "field", list("Lgame/Living;f_1_:I"));
		ClassNode node = renamed(Map.of(),
				method("handle", "()V", annotation(INJECT, "target", list(desc))),
				method("defined", "()V", definition),
				method("shadow$add", "(I)V", annotation(MIXIN + "Shadow;", "aliases", list("add", "m_2_"), "prefix", "shadow$")),
				method("other", "()V", annotation("Lmod/Note;", "method", "m_1_")));
		AnnotationNode renamed = (AnnotationNode) MixinShape.list(value(first(node, 0), "target")).get(0);
		assertEquals("method_30", value(renamed, "value"));
		assertEquals("field_1", value((AnnotationNode) MixinShape.list(value(renamed, "next")).get(0), "name"));
		assertEquals("m_1_", value(first(node, 1), "id"));
		assertEquals(List.of("Lgame/class_1;method_1()V"), value(first(node, 1), "method"));
		assertEquals(List.of("Lgame/class_1;field_1:I"), value(first(node, 1), "field"));
		assertEquals(List.of("method_30", "method_2"), value(first(node, 2), "aliases"));
		assertEquals("shadow$", value(first(node, 2), "prefix"));
		// A string of another annotation is a name on its own, as anywhere.
		assertEquals("method_1", value(first(node, 3), "method"));
	}

	/** Two recipes that each call their own version of one method differently, and share the name of the bridge to it. */
	private static final Names RECIPES = Names.parse("""
			names 1
			c game/Book game/class_1
			c game/Armor game/class_2
			c game/Input game/class_3
			c game/Any game/class_4
			m m_1_ method_1
			m m_2_ method_2
			o game/Book UP field_7
			o game/Book m_1_ (Lgame/Input;)Z method_10
			b game/Book m_1_ (Lgame/Any;)Z method_1
			o game/Armor UP field_8
			o game/Armor m_1_ (Lgame/Input;)Z method_20
			b game/Armor m_1_ (Lgame/Any;)Z method_1
			""");
	private static final Names.Supertypes RECIPE_TYPES = type -> type.equals("mod/Mixin") ? List.of("game/Book", "game/Armor") : List.of();

	/** A mixin of both recipes, renamed, with what was doubted. */
	private static List<String> ofBoth(Map<String, String> references, MethodNode... methods) {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "mod/Mixin", null, "java/lang/Object", null);
		node.invisibleAnnotations = new ArrayList<>(List.of(annotation(MIXIN + "Mixin;", "value",
				list(Type.getObjectType("game/Book"), Type.getObjectType("game/Armor")))));
		node.methods.addAll(List.of(methods));
		List<String> doubts = new ArrayList<>();
		MixinAnnotations.rename(node, RECIPES, RECIPE_TYPES, references, doubts::add);
		return doubts;
	}

	private static Object methods(MethodNode method) {
		return MixinShape.list(value(method.visibleAnnotations.get(0), "method")).stream()
				.map(one -> one instanceof ClassRenamer.Kept kept ? kept.text() : one).toList();
	}

	@Test
	void anInjectorIntoSeveralTargetsNamesTheMethodOfEach() {
		List<Object> both = List.of("method_10(Lgame/class_3;)Z", "method_20(Lgame/class_3;)Z");
		MethodNode name = method("a", "()V", annotation(INJECT, "method", list("m_1_")));
		MethodNode parameters = method("b", "()V", annotation(INJECT, "method", list(" m_1_ (Lgame/Input;)")));
		MethodNode whole = method("c", "()V", annotation(INJECT, "method", list("m_1_(Lgame/Input;)Z", "m_2_")));
		MethodNode referenced = method("d", "()V", annotation(INJECT, "method", list("matches")));
		MethodNode bridge = method("e", "()V", annotation(INJECT, "method", list("m_1_(Lgame/Any;)Z")));
		MethodNode owned = method("f", "()V", annotation(INJECT, "method", list("Lgame/Armor;m_1_(Lgame/Input;)Z")));
		List<String> doubts = ofBoth(Map.of("matches", "m_1_(Lgame/Input;)Z"), name, parameters, whole, referenced, bridge, owned);
		assertEquals(both, methods(name));
		assertEquals(both, methods(parameters));
		assertEquals(List.of("method_10(Lgame/class_3;)Z", "method_20(Lgame/class_3;)Z", "method_2"), methods(whole));
		assertEquals(both, methods(referenced));
		assertEquals(List.of("method_1(Lgame/class_4;)Z"), methods(bridge));
		assertEquals(List.of("Lgame/class_2;method_20(Lgame/class_3;)Z"), methods(owned));
		assertEquals(List.of(), doubts);
	}

	@Test
	void whatCanHoldOneNameOnlyIsReported() {
		AnnotationNode at = annotation("Lorg/spongepowered/asm/mixin/injection/At;", "value", "INVOKE", "target", "m_1_(Lgame/Input;)Z");
		List<String> doubts = ofBoth(Map.of(),
				method("m_1_", "(Lgame/Input;)Z", annotation(MIXIN + "Shadow;")),
				method("shadow$m_1_", "(Lgame/Input;)Z", annotation(MIXIN + "Shadow;")),
				method("m_1_", "(Lgame/Input;)Z", annotation(MIXIN + "Overwrite;")),
				method("callM_1_", "(Lgame/Input;)Z", annotation(INVOKER, "value", "m_1_")),
				method("getUP", "()I", annotation(ACCESSOR)),
				method("quantified", "()V", annotation(INJECT, "method", list("m_1_+"))),
				method("target", "()V", annotation(INJECT, "method", list("m_2_"), "at", list(at))),
				method("m_2_", "()V", annotation(MIXIN + "Overwrite;")),
				method("m_1_", "(Lgame/Any;)Z", annotation(MIXIN + "Overwrite;")),
				method("own", "()V"));
		assertEquals(7, doubts.size(), doubts.toString());
		assertTrue(doubts.get(0).contains("m_1_") && doubts.get(0).contains("method_10") && doubts.get(0).contains("method_20"), doubts.get(0));
		assertTrue(doubts.stream().anyMatch(doubt -> doubt.contains("field_7") && doubt.contains("field_8")), doubts.toString());
	}
}
