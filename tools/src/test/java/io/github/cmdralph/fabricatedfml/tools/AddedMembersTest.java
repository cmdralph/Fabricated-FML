package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

class AddedMembersTest {
	private static final String THING = "net/minecraft/t/Thing";
	private static final String GIVEN = "net/minecraft/t/Given";
	private static final String MIXIN = MixinWriter.PACKAGE + "net/minecraft/t/ThingMembers";
	private static AddedMembers.Result result;
	private static Map<String, String> leftOut;
	@TempDir
	static Path temp;

	@BeforeAll
	static void take() throws IOException, MetadataException {
		result = MembersGame.take(temp.resolve("patches"));
		leftOut = new TreeMap<>();
		for (Object entry : (List<?>) result.listing().get("left-out")) {
			Map<?, ?> left = (Map<?, ?>) entry;
			leftOut.put((String) left.get("key"), (String) left.get("reason"));
		}
	}

	private static ClassNode mixin(String name) {
		assertNotNull(result.classes().get(name), () -> name + " is not among " + result.classes().keySet());
		return NestedClasses.node(result.classes().get(name), 0);
	}

	private static MethodNode method(ClassNode node, String name) {
		return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
	}

	private static List<String> methods() {
		return mixin(MIXIN).methods.stream().map(method -> method.name).toList();
	}

	@Test
	void takesWhatThePatchWritesWhole() {
		assertTrue(methods().containsAll(List.of("added", "ticker", "helper", "sealed", "anonymous", "pick", "toString")), methods().toString());
		assertEquals(List.of("plain", "names", "SHARED", "seven", "computed"), mixin(MIXIN).fields.stream().map(field -> field.name).toList());
		assertEquals("net/minecraft/t/Base", mixin(MIXIN).superName);
		assertEquals(List.of("value", List.of(Type.getObjectType(THING))), mixin(MIXIN).invisibleAnnotations.get(0).values);
	}

	@Test
	void leavesOutTheRestWithTheReason() {
		// It stores the fields that are left out below.
		assertEquals("unresolved", leftOut.get(THING + "#<init>(I)V"));
		assertEquals("vanilla-code", leftOut.get(THING + "#renamed(I)I"));
		assertEquals("not-wholly-added", leftOut.get(THING + "#partial(I)I"));
		assertEquals("final-in-superclass", leftOut.get(THING + "#done()V"));
		assertEquals("overrides-vanilla", leftOut.get(THING + "#weight()I"));
		assertEquals("overrides-vanilla", leftOut.get("net/minecraft/t/Acting#once(I)I"));
		assertEquals("overrides-vanilla", leftOut.get("net/minecraft/t/Resting#once(I)I"));
		assertEquals("assertion", leftOut.get(THING + "#check(I)V"));
		assertEquals("serializable-lambda", leftOut.get(THING + "#serializable()Ljava/lang/Object;"));
		assertEquals("would-not-verify", leftOut.get(THING + "#hold()V"));
		assertEquals("retyped-field", leftOut.get(THING + "#retyped:Ljava/lang/String;"));
		assertEquals("needs-initialiser", leftOut.get(THING + "#either:Ljava/lang/String;"));
		assertEquals("interface-field", leftOut.get("net/minecraft/t/Action#LIMIT:I"));
		assertEquals("abstract-in-concrete-class", leftOut.get("net/minecraft/t/Shape#area()I"));
		assertFalse(methods().stream().anyMatch(name -> List.of("renamed", "partial", "done", "check", "serializable", "hold").contains(name)));
	}

	@Test
	void leavesOutMethodsThatNeedWhatIsNotThere() {
		String needs = "net/minecraft/t/Needs";
		assertEquals("needs-initialiser", leftOut.get(needs + "#late:I"));
		assertEquals("unresolved", leftOut.get(needs + "#direct()I"));
		assertEquals("unresolved", leftOut.get(needs + "#through()I"));
		assertEquals("unresolved", leftOut.get(needs + "#inside()Ljava/util/function/IntSupplier;"));
		// It reads a variable the patch hands to a class that is vanilla's.
		assertEquals("unresolved", leftOut.get(needs + "$1#captured()Ljava/lang/Object;"));
		List<MethodNode> left = mixin(MixinWriter.PACKAGE + needs + "Members").methods;
		assertEquals(2, left.size(), () -> left.stream().map(method -> method.name).toList().toString());
		assertEquals("kept", left.get(0).name);
	}

	@Test
	void makesStaticMembersPublicAndSyntheticAndDropsFinal() {
		int helper = method(mixin(MIXIN), "helper").access;
		assertEquals(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, helper);
		assertEquals(Opcodes.ACC_PUBLIC, method(mixin(MIXIN), "sealed").access);
	}

	@Test
	void makesHiddenInstanceFieldsPublicForTheRuntimesOwnCode() {
		ClassNode secrets = mixin(MixinWriter.PACKAGE + "net/minecraft/t/SecretsMembers");
		assertEquals(Map.of("own", Opcodes.ACC_PUBLIC, "near", Opcodes.ACC_PUBLIC, "kin", Opcodes.ACC_PROTECTED | Opcodes.ACC_FINAL,
				"tally", Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC),
				secrets.fields.stream().collect(Collectors.toMap(field -> field.name, field -> field.access)));
		assertEquals(Opcodes.ACC_PRIVATE, method(secrets, "quiet").access);
	}

	@Test
	void refersToLambdasThroughTheMixinAndToOtherMembersThroughTheTarget() {
		AbstractInsnNode dynamic = null;
		for (AbstractInsnNode insn : method(mixin(MIXIN), "ticker").instructions) {
			if (insn instanceof InvokeDynamicInsnNode) dynamic = insn;
		}
		Handle handle = (Handle) ((InvokeDynamicInsnNode) dynamic).bsmArgs[1];
		assertEquals(MIXIN, handle.getOwner());
		MethodNode lambda = method(mixin(MIXIN), handle.getName());
		for (AbstractInsnNode insn : lambda.instructions) {
			if (insn instanceof FieldInsnNode field) assertEquals(THING, field.owner);
		}
	}

	@Test
	void givesFieldsTheirFirstValuesWhereMixinLooksForThem() {
		List<String> puts = new ArrayList<>();
		for (String initialiser : List.of("<init>", "<clinit>")) {
			for (AbstractInsnNode insn : method(mixin(MIXIN), initialiser).instructions) {
				if (insn instanceof FieldInsnNode field) puts.add(initialiser + " " + field.owner + "." + field.name);
			}
		}
		assertEquals(List.of("<init> " + THING + ".names", "<init> " + THING + ".seven", "<init> " + THING + ".computed",
				"<clinit> " + THING + ".SHARED"), puts);
		assertFalse(mixin(MixinWriter.PACKAGE + "net/minecraft/t/ScreenMembers").methods.stream().anyMatch(method -> method.name.startsWith("<")));
	}

	@Test
	void setsValuesThatNeedAConstructorsParametersWhenItIsDone() {
		ClassNode given = mixin(MixinWriter.PACKAGE + GIVEN + "Members");
		assertEquals(Map.of("shout", Opcodes.ACC_PUBLIC, "later", Opcodes.ACC_PUBLIC, "holder", Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
				"seen", Opcodes.ACC_PUBLIC, "watcher", Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL),
				given.fields.stream().collect(Collectors.toMap(field -> field.name, field -> field.access)), "only a constructor may set a final field");
		assertEquals(List.of("holder", "watcher"), stored(method(given, "<init>")));
		List<MethodNode> setters = given.methods.stream().filter(method -> method.visibleAnnotations != null).toList();
		assertEquals(1, setters.size(), "the other constructor hands over to the one that sets them");
		assertEquals(List.of("shout", "seen", "later"), stored(setters.get(0)));
		assertEquals("(JLjava/lang/String;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", setters.get(0).desc);
		assertEquals(List.of("<init>(JLjava/lang/String;)V"), setters.get(0).visibleAnnotations.get(0).values.get(1));
		assertEquals("needs-initialiser", leftOut.get(GIVEN + "#changed:Ljava/lang/String;"), "it needs a parameter's later value");
		assertEquals("needs-initialiser", leftOut.get(GIVEN + "#sometimes:Ljava/lang/Object;"));
		assertEquals("needs-initialiser", leftOut.get("net/minecraft/t/Retold#first:Ljava/lang/Object;"), "vanilla hands it other things");
	}

	private static List<String> stored(MethodNode method) {
		List<String> names = new ArrayList<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD) names.add(field.name);
		}
		return names;
	}

	@Test
	void leavesOutFieldsThatAreFilledAfterTheyGetTheirValue() {
		String filled = "net/minecraft/t/Filled";
		assertEquals("needs-initialiser", leftOut.get(filled + "#FILLED:Ljava/util/List;"));
		assertEquals("needs-initialiser", leftOut.get(filled + "#held:Ljava/util/List;"));
		assertEquals(List.of("KEY", "USES_KEY"), mixin(MixinWriter.PACKAGE + filled + "Members").fields.stream().map(field -> field.name).toList());
	}

	@Test
	void findsInitialisersInTheConstructorsVanillaOnesHandOverTo() {
		ClassNode chain = mixin(MixinWriter.PACKAGE + "net/minecraft/t/ChainMembers");
		assertEquals(List.of("items"), chain.fields.stream().map(field -> field.name).toList());
		assertEquals("<init>", chain.methods.get(0).name);
		assertEquals("needs-initialiser", leftOut.get("net/minecraft/t/Chain#size:I"));
	}

	@Test
	void movesAnonymousClassesAndSwitchTablesInsideTheMixin() throws ReflectiveOperationException {
		// The platform's two anonymous classes take numbers vanilla uses for others; both still come along, vanilla's doesn't.
		List<ClassNode> inner = List.of(mixin(MIXIN + "$1"), mixin(MIXIN + "$2"), mixin(MIXIN + "$3"));
		assertFalse(inner.stream().anyMatch(node -> node.fields.stream().anyMatch(field -> field.name.equals("vanillas"))));
		for (AbstractInsnNode insn : method(mixin(MIXIN), "early").instructions) {
			if (insn instanceof TypeInsnNode made) assertTrue(result.classes().containsKey(made.desc), made.desc);
		}
		assertEquals(List.of(MIXIN + "$1", MIXIN + "$2", MIXIN + "$3"), mixin(MIXIN).innerClasses.stream().map(node -> node.name)
				.filter(name -> name.startsWith(MIXIN)).sorted().toList());
		ClassNode table = inner.stream().filter(NestedClasses::isSwitchMap).findFirst().orElseThrow();
		// Vanilla's switch over Shade shares the class; only the table the platform's code reads is written.
		assertEquals(List.of("$SwitchMap$net$minecraft$t$Colour"), table.fields.stream().map(field -> field.name).toList());
		// One table serves every switch of the file over an enum: vanilla's BLUE, then RED and GREEN.
		assertArrayEquals(new int[] {2, 3, 1}, load(table, MembersGame.fixtures().vanilla()));
	}

	@Test
	void copiesAWholeAddedClassWithItsOwnSwitchTable() throws ReflectiveOperationException {
		assertEquals(List.of(Map.of("class", THING + "$Extra", "side", "common")), result.listing().get("added-classes"));
		assertTrue(result.classes().containsKey(THING + "$Extra"));
		ClassNode table = NestedClasses.node(result.classes().get(THING + "$Extra$1Switches"), 0);
		assertArrayEquals(new int[] {2, 3, 1}, load(table, MembersGame.fixtures().vanilla()));
	}

	/** Runs a switch table's initialiser and returns the table. */
	private static int[] load(ClassNode table, Map<String, byte[]> vanilla) throws ReflectiveOperationException {
		byte[] bytes = MixinWriter.write(table, Map.of());
		ClassLoader loader = new ClassLoader(AddedMembersTest.class.getClassLoader()) {
			@Override
			protected Class<?> findClass(String name) throws ClassNotFoundException {
				String path = name.replace('.', '/');
				byte[] found = path.equals(table.name) ? bytes : vanilla.get(path + ".class");
				if (found == null) throw new ClassNotFoundException(name);
				return defineClass(name, found, 0, found.length);
			}
		};
		var field = loader.loadClass(table.name.replace('/', '.')).getDeclaredFields()[0];
		field.setAccessible(true);
		return (int[]) field.get(null);
	}

	@Test
	void splitsMixinsBySide() {
		assertEquals(List.of("net.minecraft.t.ScreenMembers"), result.config().get("client"));
		assertEquals(Stream.of("Action", "Built", "Chain", "Filled", "Given", "Kind", "Loose", "Named", "Needs", "Quad", "Secrets", "Stacked", "Swapped", "Thing")
				.map(name -> "net.minecraft.t." + name + "Members").toList(), result.config().get("mixins"));
		assertTrue((mixin(MixinWriter.PACKAGE + "net/minecraft/t/ActionMembers").access & Opcodes.ACC_INTERFACE) != 0);
		assertEquals(Boolean.TRUE, result.config().get("required"));
		assertEquals("io.github.cmdralph.fabricatedfml.neoforge.members", result.config().get("package"));
	}

	@Test
	void takesTheBridgeOfATakenMethod() {
		ClassNode screen = mixin(MixinWriter.PACKAGE + "net/minecraft/t/ScreenMembers");
		assertEquals(List.of("()Ljava/lang/Object;", "()Ljava/lang/String;"),
				screen.methods.stream().filter(method -> method.name.equals("get")).map(method -> method.desc).sorted().toList());
		assertEquals(8, screen.fields.get(0).value);
	}

	@Test
	void writesTheSameBytesEveryTimeAndRemovesOldClasses() throws IOException, MetadataException {
		AddedMembers.Result again = MembersGame.take(temp.resolve("again"));
		assertEquals(result.classes().keySet(), again.classes().keySet());
		result.classes().forEach((name, bytes) -> assertArrayEquals(bytes, again.classes().get(name), name));

		Path out = temp.resolve("out");
		Path old = out.resolve("classes/Old.class");
		Files.createDirectories(old.getParent());
		Files.write(old, new byte[1]);
		AddedMembers.write(out, result);
		assertFalse(Files.exists(old));
		assertArrayEquals(result.classes().get(MIXIN), Files.readAllBytes(out.resolve("classes/" + MIXIN + ".class")));
		String listing = Files.readString(out.resolve(AddedMembers.LISTING));
		AddedMembers.write(out, again);
		assertEquals(listing, Files.readString(out.resolve(AddedMembers.LISTING)));
		assertTrue(Files.exists(out.resolve(AddedMembers.CONFIG)));
	}
}
