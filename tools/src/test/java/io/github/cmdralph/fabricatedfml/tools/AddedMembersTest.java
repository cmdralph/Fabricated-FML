package io.github.cmdralph.fabricatedfml.tools;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;

class AddedMembersTest {
	private static final String THING = "net/minecraft/t/Thing";
	private static final String GIVEN = "net/minecraft/t/Given";
	private static AddedMembers.Result result;
	private static Applied game;
	private static Map<String, String> leftOut;
	@TempDir
	static Path temp;

	@BeforeAll
	static void take() throws IOException, MetadataException {
		result = MembersGame.take(temp.resolve("patches"));
		game = new Applied(result, MembersGame.fixtures());
		leftOut = new TreeMap<>();
		for (Object entry : (List<?>) result.listing().get("left-out")) {
			Map<?, ?> left = (Map<?, ?>) entry;
			leftOut.put((String) left.get("key"), (String) left.get("reason"));
		}
	}

	/** The file of a class's recipes. */
	private static ClassNode recipes(String name) {
		assertNotNull(result.recipes().get(name), () -> name + " is not among " + result.recipes().keySet());
		return NestedClasses.node(result.recipes().get(name), 0);
	}

	private static MethodNode method(ClassNode node, String name) {
		return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
	}

	private static List<String> methods(String name) {
		return recipes(name).methods.stream().map(method -> method.name).toList();
	}

	private static List<String> fields(String name) {
		return recipes(name).fields.stream().map(field -> field.name).toList();
	}

	private static Map<String, Integer> access(String name) {
		return recipes(name).fields.stream().collect(Collectors.toMap(field -> field.name, field -> field.access));
	}

	@Test
	void takesWhatThePatchWritesWhole() {
		assertTrue(methods(THING).containsAll(List.of("added", "ticker", "helper", "sealed", "anonymous", "pick", "toString")),
				methods(THING).toString());
		// The field of another type than the game's stands beside it; neither form sets it.
		assertEquals(List.of("SHARED", "computed", "names", "plain", "retyped", "seven"), fields(THING));
		assertEquals("net/minecraft/t/Base", game.node(THING).superName);
		Object thing = game.make(THING);
		assertEquals("thing", thing.toString());
		assertEquals(3, Applied.call(game.game(THING), "helper"));
		assertEquals(5, Applied.call(thing, "added", 5));
		assertEquals(10, Applied.call(thing, "split", 5), "the game's own method stays");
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
		assertEquals("would-not-verify", leftOut.get("net/minecraft/t/Stuck#hold()V"), "its new superclass takes other arguments");
		assertEquals("needs-initialiser", leftOut.get(THING + "#either:Ljava/lang/String;"));
		assertEquals("interface-field", leftOut.get("net/minecraft/t/Action#LIMIT:I"));
		assertEquals("abstract-in-concrete-class", leftOut.get("net/minecraft/t/Shape#area()I"));
		assertFalse(methods(THING).stream().anyMatch(name -> List.of("renamed", "partial", "done", "check", "serializable").contains(name)));
		// What passes itself where the new superclass of its superclass is asked for verifies with that superclass.
		Object thing = game.make(THING);
		Applied.call(thing, "hold");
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
		assertEquals(List.of("ffml$member$0", "kept"), methods(needs));
		assertEquals(4, ((IntSupplier) Applied.call(game.make(needs), "kept")).getAsInt());
	}

	@Test
	void givesAddedMembersThePlatformsAccessButLeavesMethodsOpenToOverride() {
		assertEquals(Opcodes.ACC_PROTECTED | Opcodes.ACC_STATIC, method(recipes(THING), "helper").access);
		assertEquals(Opcodes.ACC_PUBLIC, method(recipes(THING), "sealed").access, "a mod's subclass may have such a method");
		String secrets = "net/minecraft/t/Secrets";
		assertEquals(Map.of("own", Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "near", Opcodes.ACC_FINAL, "kin", Opcodes.ACC_PROTECTED | Opcodes.ACC_FINAL,
				"tally", Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC), access(secrets));
		assertEquals(Opcodes.ACC_PRIVATE, method(recipes(secrets), "quiet").access);
		Object made = game.make(secrets);
		assertEquals(List.of(), Applied.get(made, "own"));
		assertNotNull(Applied.get(made, "near"));
		assertNotNull(Applied.get(made, "kin"));
	}

	@Test
	void givesAddedLambdasNamesThatCannotMeetTheGames() {
		MethodNode ticker = method(recipes(THING), "ticker");
		InvokeDynamicInsnNode dynamic = null;
		for (AbstractInsnNode insn : ticker.instructions) {
			if (insn instanceof InvokeDynamicInsnNode one) dynamic = one;
		}
		Handle handle = (Handle) dynamic.bsmArgs[1];
		assertEquals(THING, handle.getOwner());
		assertTrue(handle.getName().startsWith("ffml$member$"), handle.getName());
		MethodNode lambda = method(recipes(THING), handle.getName());
		assertEquals(Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC, lambda.access);
		Object thing = game.make(THING);
		((Runnable) Applied.call(thing, "ticker")).run();
		assertEquals(1, Applied.get(thing, "count"));
	}

	@Test
	void givesFieldsTheirFirstValuesInTheGamesOwnInitialisers() {
		assertEquals(List.of("<clinit>", "<init>"), methods(THING).stream().filter(name -> name.startsWith("<")).sorted().toList());
		Object thing = game.make(THING);
		assertEquals(List.of(), Applied.get(thing, "names"));
		assertEquals(7, Applied.get(thing, "seven"));
		assertEquals(4, Applied.get(thing, "computed"));
		assertEquals(Map.of(), Applied.get(game.game(THING), "SHARED"));
		assertFalse(methods("net/minecraft/t/Screen").stream().anyMatch(name -> name.startsWith("<")), "a constant needs no initialiser");
	}

	@Test
	void setsValuesThatNeedAConstructorsParametersWhereThePlatformSetsThem() {
		assertEquals(Map.of("shout", Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "later", Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
				"holder", Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "seen", Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
				"watcher", Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL), access(GIVEN));
		assertEquals(1, methods(GIVEN).stream().filter("<init>"::equals).count(), "the other constructor hands over to the one that sets them");
		for (Object given : List.of(game.make(GIVEN, 0L, "x"), game.make(GIVEN, "x"))) {
			assertEquals("x!xx", Applied.call(given, "shout"));
			// The name was set by then, as in the platform's constructor.
			assertEquals("Given x", Applied.get(given, "seen"));
			assertEquals("watcher", Applied.get(given, "watcher").toString());
			assertNotNull(Applied.get(given, "holder"));
		}
		assertEquals("needs-initialiser", leftOut.get(GIVEN + "#changed:Ljava/lang/String;"), "it needs a parameter's later value");
		assertEquals("needs-initialiser", leftOut.get(GIVEN + "#sometimes:Ljava/lang/Object;"));
		assertEquals("needs-initialiser", leftOut.get("net/minecraft/t/Retold#first:Ljava/lang/Object;"), "vanilla hands it other things");
	}

	@Test
	void leavesOutFieldsThatAreFilledAfterTheyGetTheirValue() {
		String filled = "net/minecraft/t/Filled";
		assertEquals("needs-initialiser", leftOut.get(filled + "#FILLED:Ljava/util/List;"));
		assertEquals("needs-initialiser", leftOut.get(filled + "#held:Ljava/util/List;"));
		assertEquals(List.of("KEY", "USES_KEY"), fields(filled));
		assertEquals(List.of(), Applied.get(game.game(filled), "USES_KEY"));
	}

	@Test
	void findsInitialisersInTheConstructorsVanillaOnesHandOverTo() {
		assertEquals(List.of("items"), fields("net/minecraft/t/Chain"));
		assertEquals(List.of("<init>"), methods("net/minecraft/t/Chain"));
		assertEquals(List.of(), Applied.get(game.make("net/minecraft/t/Chain"), "items"));
		assertEquals("needs-initialiser", leftOut.get("net/minecraft/t/Chain#size:I"));
	}

	@Test
	void putsAnonymousClassesAndSwitchTablesBesideTheClassAndInItsNest() throws ReflectiveOperationException {
		// The platform's two anonymous classes take numbers vanilla uses for others; both still come along, vanilla's doesn't.
		List<ClassNode> helpers = Stream.of(1, 2, 3).map(number -> NestedClasses.node(result.classes().get(THING + "$ffml$" + number), 0)).toList();
		assertFalse(helpers.stream().anyMatch(node -> node.fields.stream().anyMatch(field -> field.name.equals("vanillas"))));
		helpers.forEach(helper -> assertEquals(THING, helper.nestHostClass));
		for (AbstractInsnNode insn : method(recipes(THING), "early").instructions) {
			if (insn instanceof TypeInsnNode made) assertTrue(result.classes().containsKey(made.desc), made.desc);
		}
		ClassNode table = helpers.stream().filter(NestedClasses::isSwitchMap).findFirst().orElseThrow();
		// Vanilla's switch over Shade shares the class; only the table the platform's code reads is written.
		assertEquals(List.of("$SwitchMap$net$minecraft$t$Colour"), table.fields.stream().map(field -> field.name).toList());
		// One table serves every switch of the file over an enum: vanilla's BLUE, then RED and GREEN.
		assertArrayEquals(new int[] {2, 3, 1}, load(table, MembersGame.fixtures().vanilla()));

		Object thing = game.make(THING);
		assertTrue(Applied.call(thing, "early") instanceof Thread);
		assertEquals("anonymous", Applied.call(thing, "anonymous").toString());
		Object[] colours = game.game("net/minecraft/t/Colour").getEnumConstants();
		assertEquals(List.of(1, 2, 0), Stream.of(colours).map(colour -> Applied.call(thing, "pick", colour)).toList());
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
		byte[] bytes = AddedClasses.write(table, Map.of());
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
	void listsEachClassWithItsSide() {
		Map<String, String> sides = ((List<?>) result.listing().get("classes")).stream().map(entry -> (Map<?, ?>) entry)
				.collect(Collectors.toMap(entry -> ((String) entry.get("target")).substring("net/minecraft/t/".length()),
						entry -> (String) entry.get("side")));
		assertEquals("client", sides.remove("Screen"));
		assertEquals(Set.of("common"), Set.copyOf(sides.values()));
		assertEquals(result.recipes().size(), ((Map<?, ?>) result.listing().get("totals")).get("recipes"));
		assertTrue((game.node("net/minecraft/t/Action").access & Opcodes.ACC_INTERFACE) != 0);
		assertNotNull(method(recipes("net/minecraft/t/Action"), "twice"));
	}

	@Test
	void takesTheBridgeOfATakenMethod() {
		ClassNode screen = recipes("net/minecraft/t/Screen");
		assertEquals(List.of("()Ljava/lang/Object;", "()Ljava/lang/String;"),
				screen.methods.stream().filter(method -> method.name.equals("get")).map(method -> method.desc).sorted().toList());
		assertEquals(8, screen.fields.get(0).value);
	}

	/** A mod's mixin can use only a field that the class has before any mixin. */
	@Test
	void aFieldOurOwnCodeAddsIsDeclaredWithoutAValue() throws IOException, MetadataException {
		String chain = "net/minecraft/t/Chain";
		AddedMembers.Result ours = MembersGame.take(temp.resolve("ours"), chain + "#size:I", "net/minecraft/t/Action#LIMIT:I");
		assertEquals(List.of("items", "size"), NestedClasses.node(ours.recipes().get(chain), 0).fields.stream().map(field -> field.name).toList());
		assertTrue(((List<?>) ours.listing().get("left-out")).stream().map(entry -> (Map<?, ?>) entry)
				.anyMatch(left -> left.get("key").equals(chain + "#size:I") && left.get("reason").equals("by-hand")));
		assertEquals(List.of(), NestedClasses.node(ours.recipes().get("net/minecraft/t/Action"), 0).fields, "an interface's field is a constant");
	}

	/** Of two of a member, one of which nothing would use, ours is the one. */
	@Test
	void whatOurOwnCodeAddsIsNotTakenThoughItCouldBe() throws IOException, MetadataException {
		String base = "net/minecraft/t/Base";
		List<String> byHand = List.of(THING + "#helper()I", THING + "#seven:I", base + "#<init>(I)V");
		assertTrue(methods(THING).contains("helper") && fields(THING).contains("seven") && methods(base).contains("<init>"));
		AddedMembers.Result ours = MembersGame.take(temp.resolve("ours"), byHand.toArray(String[]::new));
		ClassNode thing = NestedClasses.node(ours.recipes().get(THING), 0);
		assertTrue(thing.methods.stream().noneMatch(method -> method.name.equals("helper")));
		assertTrue(thing.fields.stream().anyMatch(field -> field.name.equals("seven")), "it is declared");
		assertFalse(ours.recipes().containsKey(base) && NestedClasses.node(ours.recipes().get(base), 0).methods.stream().anyMatch(method -> method.name.equals("<init>")));
		List<Map<?, ?>> left = ((List<?>) ours.listing().get("left-out")).stream().<Map<?, ?>>map(entry -> (Map<?, ?>) entry).toList();
		for (String key : byHand) {
			assertEquals(List.of("by-hand"), left.stream().filter(one -> one.get("key").equals(key)).map(one -> one.get("reason")).toList(), key);
		}
		for (Object one : (List<?>) ours.listing().get("classes")) {
			for (String kind : List.of("methods", "fields", "constructors")) {
				assertTrue(((List<?>) ((Map<?, ?>) one).get(kind)).stream().noneMatch(byHand::contains), one.toString());
			}
		}
	}

	@Test
	void writesTheSameBytesEveryTimeAndRemovesOldFiles() throws IOException, MetadataException {
		AddedMembers.Result again = MembersGame.take(temp.resolve("again"));
		assertEquals(result.recipes().keySet(), again.recipes().keySet());
		result.recipes().forEach((name, bytes) -> assertArrayEquals(bytes, again.recipes().get(name), name));
		assertEquals(result.classes().keySet(), again.classes().keySet());
		result.classes().forEach((name, bytes) -> assertArrayEquals(bytes, again.classes().get(name), name));

		Path out = temp.resolve("out");
		List<Path> old = List.of(out.resolve("classes/Old.class"), out.resolve("recipes/a/Old.recipe"));
		for (Path file : old) {
			Files.createDirectories(file.getParent());
			Files.write(file, new byte[1]);
		}
		AddedMembers.write(out, result);
		old.forEach(file -> assertFalse(Files.exists(file), file.toString()));
		assertArrayEquals(result.recipes().get(THING), Files.readAllBytes(out.resolve("recipes/" + THING + ".recipe")));
		assertArrayEquals(result.classes().get(THING + "$Extra"), Files.readAllBytes(out.resolve("classes/" + THING + "$Extra.class")));
		String listing = Files.readString(out.resolve(AddedMembers.LISTING));
		AddedMembers.write(out, again);
		assertEquals(listing, Files.readString(out.resolve(AddedMembers.LISTING)));
	}
}
