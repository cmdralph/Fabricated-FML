package io.github.cmdralph.fabricatedfml.core.patch;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.translate.Seams;

class GamePatchesTest {
	private static final Map<String, byte[]> GAME = MixinFixture.classes("""
			package game;
			public class Level {
				public static int first() { return 1; }
				public static int second() { return 2; }
			}
			""", "package game; public class Sky { }", "package game; public class Mob { }", "package game; public class Base { }");

	private static final Map<String, byte[]> PLATFORM = MixinFixture.classes("""
			package game;
			public class Level {
				public static int added = 0;
				public static int first() { return 10; }
				public static int second() { return 20; }
				public static int more() { return 30; }
				public static int hooked() { return 40; }
			}
			""");

	private static final String LEVEL = "game/Level";
	private static final String HOOKS = ClassRecipes.HOOKS + LEVEL + ClassRecipes.SUFFIX;
	private static final String MEMBERS = ClassRecipes.MEMBERS + LEVEL + ClassRecipes.SUFFIX;
	private static final ClassShapes SHAPES = new ClassShapes(Map.of("game/Mob", "game/Base"), Set.of(), Map.of(), Map.of());

	@TempDir
	Path folder;

	private final Map<String, byte[]> files = new HashMap<>(Map.of(
			HOOKS, TestRecipes.file(GAME.get(LEVEL), PLATFORM.get(LEVEL), List.of("first()I", "second()I", "hooked()I")),
			MEMBERS, TestRecipes.file(GAME.get(LEVEL), PLATFORM.get(LEVEL), List.of("more()I"), "added")));
	private final List<String> read = new ArrayList<>();

	private GamePatches patches() {
		return new GamePatches(files.keySet(), path -> {
			read.add(path);
			return files.get(path);
		}, SHAPES);
	}

	private static int run(byte[] level, String method) throws ReflectiveOperationException {
		Class<?> type = new ClassLoader(GamePatchesTest.class.getClassLoader()) {
			Class<?> define() {
				return defineClass(null, level, 0, level.length);
			}
		}.define();
		return (Integer) type.getMethod(method).invoke(null);
	}

	private static Set<String> members(byte[] type) {
		return Set.copyOf(TestRecipes.node(type).methods.stream().map(method -> method.name).filter(name -> !name.startsWith("<")).toList());
	}

	@Test
	void aClassGetsTheWantedHooksAndAllThatIsAdded() throws Exception {
		GamePatches.Patched patched = patches().patch(LEVEL, GAME.get(LEVEL), "first()I"::equals);
		assertNull(patched.failure());
		assertEquals(Map.of(), patched.refused());
		assertEquals(10, run(patched.bytes(), "first"));
		assertEquals(2, run(patched.bytes(), "second"));
		assertEquals(30, run(patched.bytes(), "more"));
		assertEquals(Set.of("first", "second", "more"), members(patched.bytes()));
		assertEquals("added", TestRecipes.node(patched.bytes()).fields.get(0).name);
		assertEquals(Set.of("first()I", "second()I", "hooked()I"), patches().hooks(LEVEL));
		assertEquals(Set.of(), patches().hooks("game/Sky"));
	}

	@Test
	void aClassWithoutChangesKeepsItsBytesAndAShapeIsOne() throws IOException {
		byte[] sky = GAME.get("game/Sky");
		assertSame(sky, patches().patch("game/Sky", sky, method -> true).bytes());
		byte[] mob = patches().patch("game/Mob", GAME.get("game/Mob"), method -> true).bytes();
		assertEquals("game/Base", TestRecipes.node(mob).superName);
		assertEquals(Set.of(LEVEL, "game/Mob"), patches().classes(Set.of(LEVEL, "game/Sky")));
		assertEquals(Set.of(LEVEL, "game/Mob"), patches().classes(Set.of()), "what is added is added without any hook");
	}

	@Test
	void aConstructorThatGetsItsNewSuperclassWithoutItsHookIsSaid() throws Exception {
		Map<String, byte[]> game = MixinFixture.classes("package game; public class Part { public Part(int size) { } }");
		Map<String, byte[]> platform = MixinFixture.classes("package game; public class Base { public Base(String name) { } }",
				"package game; public class Part extends Base { public Part(int size) { super(\"part\"); } }");
		String path = ClassRecipes.HOOKS + "game/Part" + ClassRecipes.SUFFIX;
		byte[] hook = TestRecipes.file(game.get("game/Part"), platform.get("game/Part"), List.of("<init>(I)V"));
		ClassShapes shapes = new ClassShapes(Map.of("game/Part", "game/Base"), Set.of(), Set.of(),
				Map.of("game/Part", Map.of("<init>(I)V", List.of("(Ljava/lang/String;)V", "null"))), Map.of(), Map.of());
		GamePatches patches = new GamePatches(List.of(path), name -> name.equals(path) ? hook : null, shapes);
		PatchedGame made = PatchedGame.of(new TranslationCache(folder, true, true), List.of("key"), patches, game::get,
				Seams.parse("{\"seams\": []}"), List.of(), Map.of("game/Part", Set.of("<init>(I)V")));
		assertEquals(List.of("game.Part.<init>(I)V is the game's, so what game.Base sets up there is missing"), made.warnings());
		assertEquals(List.of(), made.errors());
	}

	@Test
	void aClassThatIsMadeConcreteIsPatched() {
		GamePatches patches = new GamePatches(List.of(), name -> null, new ClassShapes(Map.of(), Set.of(), Set.of("game/Kind"), Map.of(), Map.of(), Map.of()));
		assertEquals(Set.of("game/Kind"), patches.classes(Set.of()));
	}

	/** The classes that hooks and additions bring along use the private members of the game's class they stand in. */
	@Test
	void theHelpersOfHooksAndOfAdditionsBelongToTheirClass() throws IOException {
		List<String> helpers = List.of(LEVEL + "$ffml$1", LEVEL + "$ffmlhook$1");
		GamePatches patches = new GamePatches(List.of(), name -> null, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of(LEVEL, helpers)));
		assertEquals(Set.of(LEVEL), patches.classes(Set.of()));
		assertEquals(helpers, TestRecipes.node(patches.patch(LEVEL, GAME.get(LEVEL), method -> false).bytes()).nestMembers);
		assertEquals(helpers, TestRecipes.node(patches.over(GAME::get, Map.of()).read(LEVEL)).nestMembers);
	}

	@Test
	void aClassWhoseAdditionsDontFitStaysTheGames() throws IOException {
		byte[] other = MixinFixture.classes("package game; public class Level { public static int first() { return 7; } }").get(LEVEL);
		// Its additions copy from a method this game doesn't have as the recipes know it.
		files.put(MEMBERS, TestRecipes.file(GAME.get(LEVEL), PLATFORM.get(LEVEL), List.of("second()I")));
		GamePatches.Patched patched = patches().patch(LEVEL, other, method -> true);
		assertNotNull(patched.failure());
		assertSame(other, patched.bytes());
		assertSame(other, patches().over(name -> other, Map.of()).read(LEVEL), "the checks never fail on a class");
		files.put(MEMBERS, new byte[] {1, 2, 3});
		assertNotNull(patches().patch(LEVEL, GAME.get(LEVEL), method -> true).failure());
	}

	@Test
	void aHookThatDoesNotFitIsLeftOutWithWhy() throws Exception {
		byte[] other = MixinFixture.classes("package game; public class Level { public static int first() { return 7; } "
				+ "public static int second() { return 2; } }").get(LEVEL);
		GamePatches.Patched patched = patches().patch(LEVEL, other, method -> !method.equals("hooked()I"));
		assertEquals(Set.of("first()I"), patched.refused().keySet());
		assertNull(patched.failure());
		assertEquals(7, run(patched.bytes(), "first"));
		assertEquals(20, run(patched.bytes(), "second"));
	}

	@Test
	void theChecksSeeAllHooksButTheKeptOnesAndPatchOnlyWhatIsRead() throws Exception {
		ClassBytesSource source = patches().over(GAME::get, Map.of(LEVEL, Set.of("second()I")));
		assertTrue(source.contains(LEVEL));
		assertTrue(source.memoised().contains(LEVEL));
		assertEquals(List.of(), read);
		byte[] level = source.read(LEVEL);
		assertEquals(10, run(level, "first"));
		assertEquals(2, run(level, "second"));
		assertEquals(40, run(level, "hooked"));
		// What is added is there for every check, whatever stays the game's: nothing else has to list it.
		assertEquals(30, run(patches().over(GAME::get, Map.of(LEVEL, Set.of("first()I", "second()I", "hooked()I"))).read(LEVEL), "more"));
		assertEquals("added", TestRecipes.node(level).fields.get(0).name);
		assertNull(source.read("game/Absent"));
		assertArrayEquals(GAME.get("game/Sky"), source.read("game/Sky"));
	}

	@Test
	void theGameGetsTheHooksOfNeededSeamsAndAllOfAClassMixedInto() throws IOException, JsonException {
		GamePatches patches = patches();
		assertEquals(Map.of(), wanted(patches, Set.of(), Map.of()));
		assertEquals(Map.of(LEVEL, Set.of("first()I")), wanted(patches, Set.of("api/A"), Map.of()));
		assertEquals(Map.of(LEVEL, Set.of("first()I", "second()I", "hooked()I")), wanted(patches, Set.of("@game/Level"), Map.of()));
		assertEquals(Map.of(LEVEL, Set.of("second()I", "hooked()I")),
				wanted(patches, Set.of("@game/Level"), Map.of(LEVEL, Set.of("first()I"))));
		assertEquals(Map.of(), wanted(patches, Set.of("api/A"), Map.of(LEVEL, Set.of("first()I"))));
	}

	private static Map<String, Set<String>> wanted(GamePatches patches, Set<String> hit, Map<String, Set<String>> kept)
			throws IOException, JsonException {
		return PatchedGame.wanted(patches, seams().methods(hit), Seams.mixed(hit), kept);
	}

	/** Two seams, each with a method of the level. */
	private static Seams seams() throws JsonException {
		return Seams.parse("{\"seams\": [{\"id\": \"a\", \"triggers\": [\"api/A\"], \"methods\": {\"game/Level\": [\"first()I\"]}},"
				+ "{\"id\": \"b\", \"triggers\": [\"api/B\"], \"methods\": {\"game/Level\": [\"second()I\"]}}]}");
	}

	private PatchedGame made(TranslationCache cache, String game, ClassBytesSource classes, Set<String> hit, Map<String, Set<String>> kept)
			throws IOException, JsonException {
		return PatchedGame.of(cache, List.of(game), patches(), classes, seams(), hit, kept);
	}

	@Test
	void theGamesJarIsMadeOnceAndHoldsOnlyWhatChanged() throws Exception {
		TranslationCache cache = new TranslationCache(folder, true, true);
		PatchedGame made = made(cache, "game 1", GAME::get, Set.of("api/A"), Map.of());
		try (ZipFile jar = new ZipFile(made.jar().toFile())) {
			assertEquals(List.of("game/", "game/Level.class", "game/Mob.class"), jar.stream().map(entry -> entry.getName()).toList());
			assertEquals(10, run(jar.getInputStream(jar.getEntry("game/Level.class")).readAllBytes(), "first"));
		}
		assertEquals(List.of(), made.errors());
		assertEquals(List.of(), made.warnings());
		read.clear();
		ClassBytesSource untouchable = name -> {
			throw new AssertionError("read " + name);
		};
		assertEquals(made, made(cache, "game 1", untouchable, Set.of("api/A"), Map.of()));
		Seams unread = Seams.deferred("{\"seams\": []}", () -> {
			throw new AssertionError("the generated seams were read");
		});
		assertEquals(made, PatchedGame.of(cache, List.of("game 1"), patches(), untouchable, unread, Set.of("api/A"), Map.of()));
		assertEquals(List.of(), read, "no recipe either");
		for (PatchedGame other : List.of(made(cache, "game 2", GAME::get, Set.of("api/A"), Map.of()),
				made(cache, "game 1", GAME::get, Set.of("api/B"), Map.of()),
				made(cache, "game 1", GAME::get, Set.of("api/A", "@game/Level"), Map.of()),
				made(cache, "game 1", GAME::get, Set.of("api/A"), Map.of(LEVEL, Set.of("first()I"))))) {
			assertNotEquals(made.jar(), other.jar());
		}
	}

	/** A server has no classes of the client, though the recipes have. */
	@Test
	void aClassTheGameDoesNotHaveIsLeftOut() throws IOException, JsonException {
		files.put(ClassRecipes.MEMBERS + "game/Screen" + ClassRecipes.SUFFIX, files.get(MEMBERS));
		files.put(ClassRecipes.HOOKS + "game/Button" + ClassRecipes.SUFFIX, files.get(HOOKS));
		PatchedGame made = made(new TranslationCache(folder, true, true), "server", GAME::get, Set.of("@game/Button"), Map.of());
		try (ZipFile jar = new ZipFile(made.jar().toFile())) {
			assertEquals(List.of("game/", "game/Level.class", "game/Mob.class"), jar.stream().map(entry -> entry.getName()).toList());
		}
		assertEquals(List.of(), made.errors());
		assertEquals(List.of(), made.warnings());
	}

	private static final Map<String, byte[]> ABOVE = MixinFixture.classes("""
			package game;
			public class Sky {
				public static int noon() { return 1; }
				public static int dusk() { return 2; }
				public static int night() { return 3; }
			}
			""", "package game; public class Sun { public static int rise() { return 4; } }");

	/** Hooks of two more classes, and what each hook relies on: one of each of its groups. */
	private Map<String, byte[]> relying() {
		Map<String, byte[]> platforms = MixinFixture.classes("""
				package game;
				public class Sky {
					public static int noon() { return 10; }
					public static int dusk() { return 20; }
					public static int night() { return 30; }
				}
				""", "package game; public class Sun { public static int rise() { return 40; } }");
		files.put(ClassRecipes.HOOKS + "game/Sky" + ClassRecipes.SUFFIX,
				TestRecipes.file(ABOVE.get("game/Sky"), platforms.get("game/Sky"), List.of("noon()I", "dusk()I", "night()I")));
		files.put(ClassRecipes.HOOKS + "game/Sun" + ClassRecipes.SUFFIX,
				TestRecipes.file(ABOVE.get("game/Sun"), platforms.get("game/Sun"), List.of("rise()I")));
		files.put(GamePatches.NEEDS, ("{\"game/Level#first()I\": [[\"game/Level#second()I\"]],"
				+ "\"game/Sky#noon()I\": [[\"game/Level#first()I\"]], \"game/Sky#night()I\": [[\"game/Sky#noon()I\"]],"
				+ "\"game/Sky#dusk()I\": [[\"game/Level#second()I\", \"game/Level#hooked()I\"]],"
				+ "\"game/Sun#rise()I\": [[\"game/Sky#night()I\"]]}").getBytes(StandardCharsets.UTF_8));
		Map<String, byte[]> game = new HashMap<>(GAME);
		game.putAll(ABOVE);
		return game;
	}

	private static byte[] in(PatchedGame made, String type) throws IOException {
		try (ZipFile jar = new ZipFile(made.jar().toFile())) {
			ZipEntry entry = jar.getEntry(type + ".class");
			return entry == null ? null : jar.getInputStream(entry).readAllBytes();
		}
	}

	private static String relies(String hook, String on) {
		return hook + " stays the game's: it relies on " + on + ", which stays the game's";
	}

	@Test
	void aHookThatReliesOnOneRefusedWhilePatchingStaysTheGamesToo() throws Exception {
		Map<String, byte[]> game = relying();
		game.put(LEVEL, MixinFixture.classes("package game; public class Level { public static int first() { return 1; } "
				+ "public static int second() { return 5; } }").get(LEVEL));
		TranslationCache cache = new TranslationCache(folder, true, true);
		Set<String> mixed = Set.of("@game/Level", "@game/Sky", "@game/Sun");
		PatchedGame made = made(cache, "game", game::get, mixed, Map.of());
		assertEquals(1, run(in(made, LEVEL), "first"));
		assertEquals(5, run(in(made, LEVEL), "second"));
		assertEquals(40, run(in(made, LEVEL), "hooked"));
		assertEquals(1, run(in(made, "game/Sky"), "noon"));
		assertEquals(20, run(in(made, "game/Sky"), "dusk"), "one of those it may rely on is there");
		assertEquals(3, run(in(made, "game/Sky"), "night"));
		assertNull(in(made, "game/Sun"), "it has nothing of the platform's left");
		assertEquals(List.of(), made.errors());
		assertEquals(5, made.warnings().size(), made.warnings().toString());
		assertEquals(relies("game.Level.first()I", "game.Level#second"), made.warnings().get(0));
		assertTrue(made.warnings().get(1).startsWith("game.Level.second()I stays the game's: Something else"), made.warnings().get(1));
		assertEquals(List.of(relies("game.Sky.night()I", "game.Sky#noon"), relies("game.Sky.noon()I", "game.Level#first"),
				relies("game.Sun.rise()I", "game.Sky#night")), made.warnings().subList(2, 5));
		assertEquals(made, made(cache, "game", name -> {
			throw new AssertionError("read " + name);
		}, mixed, Map.of()));

		// What a mod keeps out and what is refused are one group together.
		PatchedGame both = made(cache, "game", game::get, mixed, Map.of(LEVEL, Set.of("hooked()I")));
		assertNull(in(both, "game/Sky"));
	}

	@Test
	void whatReliesOnAHookOfAClassThatGotNoneStaysTheGames() throws Exception {
		Map<String, byte[]> game = relying();
		files.put(MEMBERS, new byte[] {1});
		PatchedGame made = made(new TranslationCache(folder, true, true), "game", game::get, Set.of("@game/Level", "@game/Sky"), Map.of());
		assertEquals(1, made.errors().size(), made.errors().toString());
		assertEquals(List.of(relies("game.Sky.dusk()I", "game.Level#second"), relies("game.Sky.night()I", "game.Sky#noon"),
				relies("game.Sky.noon()I", "game.Level#first")), made.warnings());
		assertNull(in(made, "game/Sky"));
	}

	/** The mods are checked before the game's classes are made, and have to be checked against what those will be. */
	@Test
	void theModsAreCheckedAgainstWhatTheGameGetsWhereAHookIsRefused() throws Exception {
		Map<String, byte[]> game = relying();
		game.put(LEVEL, MixinFixture.classes("package game; public class Level { public static int first() { return 1; } "
				+ "public static int second() { return 5; } }").get(LEVEL));
		TranslationCache cache = new TranslationCache(folder, true, true);
		FabricEffects effects = FabricEffects.of(cache, "fabric-mods", List.of(), game::get, ClassBytesSource.EMPTY, patches(), true, () -> { });
		ClassBytesSource checked = patches().over(game::get, effects.gone());
		assertEquals(1, run(checked.read(LEVEL), "first"), "it relies on second, which is refused");
		assertEquals(40, run(checked.read(LEVEL), "hooked"));
		assertEquals(1, run(checked.read("game/Sky"), "noon"));
		assertEquals(20, run(checked.read("game/Sky"), "dusk"), "one of those it may rely on is there");
		assertEquals(3, run(checked.read("game/Sky"), "night"));
		assertEquals(4, run(checked.read("game/Sun"), "rise"));
		assertEquals(List.of(), effects.clashes(), "no Fabric mod has any part in it");
		assertEquals(effects, FabricEffects.of(cache, "fabric-mods", List.of(), name -> {
			throw new AssertionError("read " + name);
		}, ClassBytesSource.EMPTY, patches(), true, () -> { }));
	}

	@Test
	void whatCouldNotBePutInIsSaidAlsoFromTheCache() throws IOException, JsonException {
		TranslationCache cache = new TranslationCache(folder, true, true);
		Map<String, byte[]> other = new HashMap<>(GAME);
		other.put(LEVEL, MixinFixture.classes("package game; public class Level { public static int first() { return 7; } }").get(LEVEL));
		files.put(MEMBERS, TestRecipes.file(GAME.get(LEVEL), PLATFORM.get(LEVEL), List.of("more()I")));
		PatchedGame made = made(cache, "game", other::get, Set.of("api/A"), Map.of());
		assertEquals(1, made.warnings().size(), made.warnings().toString());
		assertTrue(made.warnings().get(0).startsWith("game.Level.first()I stays the game's: "), made.warnings().get(0));
		files.put(MEMBERS, new byte[] {1});
		PatchedGame broken = made(cache, "broken", other::get, Set.of(), Map.of());
		assertTrue(broken.errors().get(0).startsWith("Nothing of the platform's could be put into game.Level: "), broken.errors().toString());
		assertEquals(broken, made(cache, "broken", other::get, Set.of(), Map.of()));
	}
}
