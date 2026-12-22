package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

/** The constructors and record components taken from {@link MembersGame}. */
class AddedConstructorsTest {
	private static final String PACKAGE = "net/minecraft/t/";
	private static final String BUILT = PACKAGE + "Built";

	private static AddedMembers.Result result;
	private static final Map<String, String> LEFT_OUT = new TreeMap<>();
	@TempDir
	static Path temp;

	@BeforeAll
	static void take() throws IOException, MetadataException {
		result = MembersGame.take(temp);
		for (Object entry : (List<?>) result.listing().get("left-out")) {
			Map<?, ?> left = (Map<?, ?>) entry;
			LEFT_OUT.put(((String) left.get("key")).substring(PACKAGE.length()), (String) left.get("reason"));
		}
	}

	private static Map<?, ?> entry(String name) {
		return (Map<?, ?>) ((List<?>) result.listing().get("classes")).stream()
				.filter(entry -> ((Map<?, ?>) entry).get("target").equals(PACKAGE + name)).findFirst().orElseThrow();
	}

	private static List<String> constructors(String name) {
		return ((List<?>) entry(name).get("constructors")).stream().map(key -> ((String) key).substring((PACKAGE + name).length() + 7)).toList();
	}

	private static ClassNode carrier(String name) {
		return NestedClasses.node(result.classes().get(ConstructorWriter.name(PACKAGE + name)), 0);
	}

	private static MethodNode method(ClassNode node, String name, String desc) {
		return node.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(desc)).findFirst().orElseThrow();
	}

	@Test
	void takesTheConstructorsThePatchWritesWhole() {
		assertEquals(List.of("(ILjava/lang/String;)V", "(J)V", "(Ljava/lang/String;)V"), constructors("Built"));
		assertEquals(List.of("(I)V"), constructors("Base"));
		assertNull(entry("Base").get("mixin"));
		assertEquals(List.of("()V", "(ILjava/lang/Object;)V"), constructors("Loose"));
		assertEquals(List.of("(II)V"), constructors("Swapped"));
		// Base's one, Built's three, Kind's one, Loose's two, Named's one and Swapped's one.
		assertEquals(9, ((Map<?, ?>) result.listing().get("totals")).get("constructors"));
	}

	@Test
	void leavesOutTheOtherConstructorsWithTheReason() {
		assertEquals("needs-inner-class", LEFT_OUT.get("Built#<init>(Z)V"));
		assertEquals("unresolved", LEFT_OUT.get("Built#<init>(C)V"), "what it hands over to is left out");
		assertEquals("unresolved", LEFT_OUT.get("Built#<init>(S)V"), "and then what hands over to it");
		assertEquals("would-not-verify", LEFT_OUT.get("Built#<init>(Lnet/neoforged/t/Holder;)V"));
		assertEquals("serializable-lambda", LEFT_OUT.get("Built#<init>(Ljava/io/Serializable;)V"));
		assertEquals("vanilla-code", LEFT_OUT.get("Built#<init>(II)V"));
		assertEquals("not-wholly-added", LEFT_OUT.get("Partial#<init>(Ljava/lang/Object;I)V"));
		assertEquals("vanilla-initialiser", LEFT_OUT.get("Listed#<init>(I)V"));
		assertEquals("unresolved", LEFT_OUT.get("Chain#<init>(I)V"), "it stores a field that is left out");
	}

	@Test
	void carriesConstructorsThatReferToTheTargetAndNameVanillasSuperclass() {
		ClassNode carrier = carrier("Base");
		assertEquals("java/lang/Object", carrier.superName);
		assertNull(carrier.invisibleAnnotations);
		for (AbstractInsnNode insn : method(carrier, "<init>", "(I)V").instructions) {
			if (insn instanceof MethodInsnNode call) assertEquals("java/lang/Object", call.owner);
		}
		for (AbstractInsnNode insn : method(carrier("Built"), "<init>", "(ILjava/lang/String;)V").instructions) {
			if (insn instanceof FieldInsnNode put && put.getOpcode() == Opcodes.PUTFIELD) assertEquals(BUILT, put.owner);
		}
	}

	@Test
	void givesLambdasNamesOfTheirOwnInTheTarget() {
		ClassNode carrier = carrier("Built");
		Map<String, Integer> lambdas = new TreeMap<>();
		for (MethodNode method : carrier.methods) {
			if (!method.name.equals("<init>")) lambdas.put(method.name, method.access);
		}
		int expected = Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC;
		assertEquals(Map.of("ffml$new$0", expected | Opcodes.ACC_STATIC, "ffml$new$1", expected), lambdas);
		List<String> handles = new ArrayList<>();
		for (MethodNode method : carrier.methods) {
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof InvokeDynamicInsnNode dynamic) {
					Handle handle = (Handle) dynamic.bsmArgs[1];
					handles.add(handle.getOwner() + "." + handle.getName());
				}
			}
		}
		assertEquals(List.of(BUILT + ".ffml$new$0", BUILT + ".ffml$new$1"), handles.stream().sorted().toList());
	}

	@Test
	void takesARecordsAddedComponentsWithTheirFirstValues() {
		assertEquals(List.of(PACKAGE + "Kind#natural()Z"), entry("Kind").get("methods"));
		assertEquals(List.of(PACKAGE + "Kind#natural:Z"), entry("Kind").get("fields"));
		assertEquals(List.of("(JIZ)V"), constructors("Kind"), "the compiler's canonical constructor is nobody's code");
		ClassNode kind = NestedClasses.node(result.classes().get(MixinWriter.name(PACKAGE + "Kind")), 0);
		assertEquals(List.of("natural"), kind.methods.stream().map(method -> method.name).toList(), "false needs no initialiser");

		ClassNode quad = NestedClasses.node(result.classes().get(MixinWriter.name(PACKAGE + "Quad")), 0);
		assertEquals(List.of("tag", "names", "size"), quad.fields.stream().map(field -> field.name).toList());
		List<Object> values = new ArrayList<>();
		for (AbstractInsnNode insn : method(quad, "<init>", "()V").instructions) {
			if (insn instanceof LdcInsnNode ldc) values.add(ldc.cst);
			if (insn instanceof TypeInsnNode made) values.add(made.desc);
			if (insn instanceof MethodInsnNode call) values.add(call.name);
			if (insn instanceof FieldInsnNode put) values.add(put.name);
		}
		assertEquals(List.of("<init>", "none", "tag", "java/util/ArrayList", "<init>", "names", "of", "size", "size"), values);
		assertEquals(List.of("extra"), NestedClasses.node(result.classes().get(MixinWriter.name(PACKAGE + "Loose")), 0).fields.stream()
				.map(field -> field.name).toList());
	}

	@Test
	void takesTheBridgeOfAComponentsAccessor() {
		ClassNode named = NestedClasses.node(result.classes().get(MixinWriter.name(PACKAGE + "Named")), 0);
		assertEquals(List.of("()Ljava/lang/Object;", "()Ljava/lang/String;"),
				named.methods.stream().filter(method -> method.name.equals("get")).map(method -> method.desc).sorted().toList());
	}

	@Test
	void leavesOutComponentsWhoseValueOrAccessorCannotBeGiven() {
		assertEquals("needs-initialiser", LEFT_OUT.get("Quad#derived:Ljava/lang/String;"));
		assertEquals("needs-initialiser", LEFT_OUT.get("Quad#derived()Ljava/lang/String;"));
		assertEquals("unresolved", LEFT_OUT.get("Quad#<init>(ILjava/lang/String;Ljava/util/List;ILjava/lang/String;)V"));
		assertEquals("needs-initialiser", LEFT_OUT.get("Tight#extra:I"));
		assertEquals("not-wholly-added", LEFT_OUT.get("Odd#twice:I"));
		assertEquals("not-wholly-added", LEFT_OUT.get("Odd#twice()I"));
	}

	@Test
	void givesFieldsValuesReadFromStaticFieldsThatAreThere() {
		ClassNode built = NestedClasses.node(result.classes().get(MixinWriter.name(BUILT)), 0);
		List<String> reads = new ArrayList<>();
		for (AbstractInsnNode insn : method(built, "<init>", "()V").instructions) {
			if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC) reads.add(field.name);
		}
		assertEquals(List.of("GREEN"), reads);
		assertEquals("needs-initialiser", LEFT_OUT.get("Reads#from:Ljava/lang/Object;"), "what it reads is left out");
		assertEquals("needs-initialiser", LEFT_OUT.get("Listed#UNSET:Ljava/lang/Object;"));
		assertEquals(List.of("kept"), NestedClasses.node(result.classes().get(MixinWriter.name(PACKAGE + "Swapped")), 0).fields.stream()
				.map(field -> field.name).toList(), "vanilla's constructor was replaced, the declaration's value was not");
	}

	@Test
	void tellsAnObjectMadeInAConstructorFromHandingOver() {
		ClassNode copies = NestedClasses.node(MembersGame.fixtures().patched().get(PACKAGE + "Copies.class"), 0);
		assertNull(FieldValues.handsOverTo(copies, method(copies, "<init>", "(I)V")), "it calls super(...), then makes a Copies");
		assertNotNull(FieldValues.handsOverTo(copies, method(copies, "<init>", "()V")));
		assertEquals("needs-initialiser", LEFT_OUT.get("Copies#hidden:Z"));
	}

	@Test
	void keepsADeclarationsValueWhereAConstructorAssignsAgain() {
		ClassNode stacked = NestedClasses.node(result.classes().get(MixinWriter.name(PACKAGE + "Stacked")), 0);
		assertEquals(List.of("life", "owner"), stacked.fields.stream().map(field -> field.name).toList());
		List<Integer> numbers = new ArrayList<>();
		for (AbstractInsnNode insn : method(stacked, "<init>", "()V").instructions) {
			if (insn instanceof IntInsnNode number) numbers.add(number.operand);
		}
		assertEquals(List.of(6000), numbers);
		MethodNode setter = stacked.methods.stream().filter(method -> method.visibleAnnotations != null).findFirst().orElseThrow();
		assertEquals("(ILorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", setter.desc);
		List<String> stored = new ArrayList<>();
		for (AbstractInsnNode insn : setter.instructions) {
			if (insn instanceof FieldInsnNode field) stored.add(field.name);
		}
		assertEquals(List.of("life", "owner"), stored);
	}

	@Test
	void writesTheSameConstructorClassesEveryTime() throws IOException, MetadataException {
		AddedMembers.Result again = MembersGame.take(temp.resolve("again"));
		result.classes().forEach((name, bytes) -> assertArrayEquals(bytes, again.classes().get(name), name));
		assertEquals(result.listing().toString(), again.listing().toString());
	}

	@Test
	void takesWhatNeedsAMemberOfOurs(@TempDir Path patches) throws IOException, MetadataException {
		String derived = PACKAGE + "Quad#derived:Ljava/lang/String;";
		String constructor = PACKAGE + "Quad#<init>(ILjava/lang/String;Ljava/util/List;ILjava/lang/String;)V";
		AddedMembers.Result helped = MembersGame.take(patches, derived);
		Map<Object, Object> reasons = new java.util.HashMap<>();
		((List<?>) helped.listing().get("left-out")).forEach(left -> reasons.put(((Map<?, ?>) left).get("key"), ((Map<?, ?>) left).get("reason")));
		assertEquals("by-hand", reasons.get(derived));
		assertNull(reasons.get(constructor));
	}

	@Test
	void readsTheListOfOurMembers() {
		assertEquals(java.util.Set.of("a/B#c:I", "a/B#d()V"), AddedMembers.byHand("// why\na/B#c:I // this\n\na/B#d()V\n"));
		assertThrows(IllegalArgumentException.class, () -> AddedMembers.byHand("a/B"));
	}
}
