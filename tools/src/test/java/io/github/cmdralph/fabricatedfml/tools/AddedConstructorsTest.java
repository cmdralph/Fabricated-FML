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
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

/** The constructors and record components taken from {@link MembersGame}. */
class AddedConstructorsTest {
	private static final String PACKAGE = "net/minecraft/t/";
	private static final String BUILT = PACKAGE + "Built";

	private static AddedMembers.Result result;
	private static Applied game;
	private static final Map<String, String> LEFT_OUT = new TreeMap<>();
	@TempDir
	static Path temp;

	@BeforeAll
	static void take() throws IOException, MetadataException {
		result = MembersGame.take(temp);
		game = new Applied(result, MembersGame.fixtures());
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

	/** The file of a class's recipes. */
	private static ClassNode recipes(String name) {
		return NestedClasses.node(result.recipes().get(PACKAGE + name), 0);
	}

	private static List<String> fields(String name) {
		return recipes(name).fields.stream().map(field -> field.name).toList();
	}

	private static MethodNode method(ClassNode node, String name, String desc) {
		return node.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(desc)).findFirst().orElseThrow();
	}

	@Test
	void takesTheConstructorsThePatchWritesWhole() {
		assertEquals(List.of("(C)V", "(ILjava/lang/String;)V", "(J)V", "(Ljava/lang/String;)V", "(Lnet/neoforged/t/Holder;)V", "(S)V", "(Z)V"),
				constructors("Built"));
		assertEquals(List.of("(I)V"), constructors("Base"));
		assertEquals(List.of("()V", "(ILjava/lang/Object;)V"), constructors("Loose"));
		assertEquals(List.of("(II)V"), constructors("Swapped"));
		// Base's one, Built's seven, Kind's one, Loose's two, Named's one and Swapped's one.
		assertEquals(13, ((Map<?, ?>) result.listing().get("totals")).get("constructors"), () -> ((List<?>) result.listing().get("classes")).stream()
				.map(entry -> String.valueOf(((Map<?, ?>) entry).get("constructors"))).toList().toString());
	}

	@Test
	void leavesOutTheOtherConstructorsWithTheReason() {
		assertEquals("serializable-lambda", LEFT_OUT.get("Built#<init>(Ljava/io/Serializable;)V"));
		assertEquals("vanilla-code", LEFT_OUT.get("Built#<init>(II)V"));
		assertEquals("not-wholly-added", LEFT_OUT.get("Partial#<init>(Ljava/lang/Object;I)V"));
		assertEquals("vanilla-initialiser", LEFT_OUT.get("Listed#<init>(I)V"));
		assertEquals("unresolved", LEFT_OUT.get("Chain#<init>(I)V"), "it stores a field that is left out");
	}

	@Test
	void bringsTheClassesAConstructorUsesAndWhatHandsOverToIt() {
		Object inner = game.make(BUILT, true);
		((Runnable) Applied.get(inner, "later")).run();
		assertEquals(1, Applied.get(inner, "id"));
		assertEquals(1, Applied.get(game.make(BUILT, 'a'), "id"));
		assertEquals(1, Applied.get(game.make(BUILT, (short) 2), "id"));
		// It passes itself where the new superclass of its superclass is asked for, which the added one makes true.
		assertEquals(2, Applied.get(game.make(BUILT, game.make("net/neoforged/t/Holder")), "id"));
	}

	@Test
	void addsConstructorsThatReferToTheTargetAndNameVanillasSuperclass() {
		for (AbstractInsnNode insn : method(recipes("Base"), "<init>", "(I)V").instructions) {
			if (insn instanceof MethodInsnNode call) assertEquals("java/lang/Object", call.owner);
		}
		for (AbstractInsnNode insn : method(recipes("Built"), "<init>", "(ILjava/lang/String;)V").instructions) {
			if (insn instanceof FieldInsnNode put && put.getOpcode() == Opcodes.PUTFIELD) assertEquals(BUILT, put.owner);
		}
		Object built = game.make(BUILT, 7, "seven");
		assertEquals(7, Applied.get(built, "id"));
		assertEquals("seven", Applied.get(built, "label"));
		assertEquals("GREEN", Applied.get(built, "colour").toString(), "the added constructor gives the other fields their values too");
	}

	@Test
	void givesLambdasNamesOfTheirOwnInTheTarget() {
		List<String> handles = new ArrayList<>();
		Map<String, Integer> lambdas = new TreeMap<>();
		for (MethodNode method : recipes("Built").methods) {
			if (method.name.startsWith("ffml$member$")) lambdas.put(method.name, method.access);
			for (AbstractInsnNode insn : method.instructions) {
				if (insn instanceof InvokeDynamicInsnNode dynamic && dynamic.bsmArgs.length > 1 && dynamic.bsmArgs[1] instanceof Handle handle) {
					handles.add(handle.getOwner() + "." + handle.getName());
				}
			}
		}
		int expected = Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC;
		assertEquals(Map.of("ffml$member$0", expected | Opcodes.ACC_STATIC, "ffml$member$1", expected), lambdas);
		assertEquals(List.of(BUILT + ".ffml$member$0", BUILT + ".ffml$member$1"), handles.stream().sorted().toList());

		Object built = game.make(BUILT, 5L);
		((Runnable) Applied.get(built, "later")).run();
		assertEquals(6, Applied.get(built, "id"));
	}

	@Test
	void takesARecordsAddedComponentsWithTheirFirstValues() {
		assertEquals(List.of(PACKAGE + "Kind#natural()Z"), entry("Kind").get("methods"));
		assertEquals(List.of(PACKAGE + "Kind#natural:Z"), entry("Kind").get("fields"));
		assertEquals(List.of("(JIZ)V"), constructors("Kind"), "the compiler's canonical constructor is nobody's code");
		assertEquals(List.of("<init>", "natural"), recipes("Kind").methods.stream().map(method -> method.name).sorted().toList());
		assertEquals(false, Applied.call(game.make(PACKAGE + "Kind", 1L, 2), "natural"), "false needs no initialiser");
		assertEquals(true, Applied.call(game.make(PACKAGE + "Kind", 1L, 2, true), "natural"));

		assertEquals(List.of("names", "size", "tag"), fields("Quad"));
		Object quad = game.make(PACKAGE + "Quad", 1);
		assertEquals("none", Applied.call(quad, "tag"));
		assertEquals(List.of(), Applied.get(quad, "names"));
		assertEquals(0, Applied.get(quad, "size"));
		assertEquals(List.of("extra"), fields("Loose"));
	}

	@Test
	void takesTheBridgeOfAComponentsAccessor() {
		assertEquals(List.of("()Ljava/lang/Object;", "()Ljava/lang/String;"),
				recipes("Named").methods.stream().filter(method -> method.name.equals("get")).map(method -> method.desc).sorted().toList());
		assertEquals("name", Applied.call(game.make(PACKAGE + "Named", 1), "get"));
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
		assertEquals("GREEN", Applied.get(game.make(BUILT, 1), "colour").toString());
		assertEquals("none", Applied.get(game.make(BUILT, 1), "label"));
		assertEquals("needs-initialiser", LEFT_OUT.get("Reads#from:Ljava/lang/Object;"), "what it reads is left out");
		assertEquals("needs-initialiser", LEFT_OUT.get("Listed#UNSET:Ljava/lang/Object;"));
		assertEquals(List.of("kept"), fields("Swapped"), "vanilla's constructor was replaced, the declaration's value was not");
		assertEquals(List.of(), Applied.get(game.make(PACKAGE + "Swapped", 1), "kept"));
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
		assertEquals(List.of("life", "owner"), fields("Stacked"));
		Object plain = game.make(PACKAGE + "Stacked");
		assertEquals(6000, Applied.get(plain, "life"));
		assertNull(Applied.get(plain, "owner"));
		Object aged = game.make(PACKAGE + "Stacked", 3);
		assertEquals(3, Applied.get(aged, "life"));
		assertEquals(3, Applied.get(aged, "owner"));
	}

	@Test
	void writesTheSameConstructorsEveryTime() throws IOException, MetadataException {
		AddedMembers.Result again = MembersGame.take(temp.resolve("again"));
		result.recipes().forEach((name, bytes) -> assertArrayEquals(bytes, again.recipes().get(name), name));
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
