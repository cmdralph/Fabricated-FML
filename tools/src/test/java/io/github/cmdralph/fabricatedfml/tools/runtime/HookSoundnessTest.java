package io.github.cmdralph.fabricatedfml.tools.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.tools.seams.Compiled;

class HookSoundnessTest {
	private static final String TICK = "public void tick() { }";

	@TempDir
	Path folder;

	private HookSoundnessGame game() {
		return new HookSoundnessGame(folder);
	}

	private static void assertFaults(HookSoundness.Result result, String... faults) {
		assertEquals(List.of(faults), result.faults());
		assertEquals(List.of(), result.unchecked());
	}

	@Test
	void findsAClassThatOnlyTheClientHas() throws Exception {
		assertFaults(game().game("World", TICK).client("Screen", "").platform("World", "public void tick() { new Screen(); }")
				.certain("World#tick()V").check(),
				"net/minecraft/World#tick()V, server: makes net/minecraft/Screen, which isn't there");
	}

	@Test
	void marksAHookThatIsNotAlwaysThere() throws Exception {
		assertFaults(game().game("World", TICK).client("Screen", "public static void open() { }")
				.platform("World", "public void tick() { Screen.open(); }").seam(List.of("x/Event"), "World#tick()V").check(),
				"net/minecraft/World#tick()V, server: calls net/minecraft/Screen, which isn't there [with its hook]");
	}

	@Test
	void findsWhatIsCaughtAndWhatALambdaOfAHookUses() throws Exception {
		assertFaults(game().game("World", TICK).other(null, "Broken", "public static class Gone extends RuntimeException { }")
				.other(null, "Lost", "public static void run() { }")
				.platform("World", "public void tick() { try { later(); } catch (other.Broken.Gone e) { } Runnable r = () -> other.Lost.run(); }\n"
						+ "public static void later() { }")
				.certain("World#tick()V").check(),
				"net/minecraft/World#tick()V, client and server: calls other/Lost, which isn't there",
				"net/minecraft/World#tick()V, client and server: catches other/Broken$Gone, which isn't there");
	}

	@Test
	void takesWhatTheGameTheLibraryTheClassPathAndJavaHave() throws Exception {
		assertFaults(game().game("World", TICK).game("Block", "public static void place() { }").library("Events", "public static void post() { }")
				.other("api", "Api", "public static void call() { }")
				.platform("World", "public void tick() { Block.place(); lib.Events.post(); other.Api.call(); new java.util.ArrayList<>().clear(); }")
				.certain("World#tick()V").check());
	}

	@Test
	void leavesOutWhatTheGamesOwnMethodUsesToo() throws Exception {
		assertFaults(game().game("World", "public void tick() { Screen.open(); }").client("Screen", "public static void open() { }")
				.platform("World", "public void tick() { Screen.open(); Screen.open(); }").certain("World#tick()V").check());
	}

	@Test
	void followsTheStaticMethodsOfTheLibraryThatAHookCalls() throws Exception {
		assertFaults(game().game("World", TICK).other(null, "Terminal", "public static void open() { }")
				.library("Console", "public static void start() { Reader.read(); }")
				.library("Reader", "public static void read() { other.Terminal.open(); }")
				.platform("World", "public void tick() { lib.Console.start(); }").certain("World#tick()V").check(),
				"net/minecraft/World#tick()V, client and server: calls other/Terminal in lib/Reader#read()V, which isn't there");
	}

	@Test
	void doesNotFollowWhatMayNotRun() throws Exception {
		// Which method a virtual call runs isn't known, and a lambda of the library's is run by what takes it.
		assertFaults(game().game("World", TICK).other(null, "Terminal", "public static void open() { }")
				.library("Console", "public void start() { other.Terminal.open(); }\n"
						+ "public static Runnable later() { return () -> other.Terminal.open(); }")
				.platform("World", "public void tick() { new lib.Console().start(); lib.Console.later(); }").certain("World#tick()V").check());
	}

	@Test
	void aServerHasNoneOfTheClientsLibraries() throws Exception {
		assertFaults(game().game("World", TICK).other("narrator", "Narrator", "public static void say() { }")
				.other("served", "Served", "public static void run() { }").clientLibrary("narrator")
				.platform("World", "public void tick() { other.Narrator.say(); other.Served.run(); }").certain("World#tick()V").check(),
				"net/minecraft/World#tick()V, server: calls other/Narrator, which isn't there");
	}

	private static final String MOOD = "public int mood;\npublic int mood() { return mood; }\npublic void tick() { }";

	@Test
	void findsAFieldThatNothingWrites() throws Exception {
		assertFaults(game().game("World", TICK).platform("World", MOOD).check(),
				"net/minecraft/World#mood()I, client and server: reads net/minecraft/World.mood, which nothing writes");
	}

	@Test
	void findsAFieldThatOnlyAHookWritesWhichMayBeLeftOut() throws Exception {
		assertFaults(game().game("World", TICK).platform("World", "public int mood;\npublic int mood() { return mood; }\n"
				+ "public void tick() { mood = 1; }").seam(List.of("x/Event"), "World#tick()V").check(),
				"net/minecraft/World#mood()I, client and server: reads net/minecraft/World.mood, which only net/minecraft/World#tick()V writes"
						+ " [where the hook of net/minecraft/World#tick()V is left out]");
	}

	@Test
	void takesTheValueThatTheGamesMethodGetsWhereTheHookIsLeftOut() throws Exception {
		assertFaults(game().game("World", TICK).platform("World", "public int mood;\npublic int mood() { return mood; }\n"
				+ "public void tick() { mood = 1; Runtime.getRuntime(); }").filled("World", "public int mood;\npublic void tick() { mood = 1; }")
				.seam(List.of("x/Event"), "World#tick()V").check());
	}

	@Test
	void findsWhatIsWrongWhereTheHookIsLeftOut() throws Exception {
		assertFaults(game().game("World", TICK).client("Screen", "public static int size() { return 1; }")
				.platform("World", "public int mood;\npublic int mood() { return mood; }\npublic void tick() { mood = 1; }")
				.filled("World", "public int mood;\npublic void tick() { mood = Screen.size(); }").seam(List.of("x/Event"), "World#tick()V").check(),
				"net/minecraft/World#tick()V, server: calls net/minecraft/Screen, which isn't there");
	}

	@Test
	void takesAWriteOfAHookThatIsAlwaysThere() throws Exception {
		assertFaults(game().game("World", TICK).platform("World", "public int mood;\npublic int mood() { return mood; }\n"
				+ "public void tick() { mood = 1; }").certain("World#tick()V").check());
	}

	@Test
	void takesAWriteOfAHookThatOneThatIsAlwaysThereReliesOn() throws Exception {
		assertFaults(game().game("World", "public void tick() { }\npublic void load() { }")
				.platform("World", "public int mood;\npublic int mood() { return mood; }\npublic void tick() { mood(); }\n"
						+ "public void load() { mood = 1; }")
				.certain("World#tick()V").seam(List.of("x/Event"), "World#load()V").needs("World#tick()V", "World#load()V").check());
	}

	@Test
	void aModsUseOfAnAddedMethodBringsTheHookThatWrites() throws Exception {
		assertFaults(game().game("World", TICK).platform("World", "public int mood;\npublic int mood() { return mood; }\n"
				+ "public void tick() { mood = 1; }").seam(List.of("net/minecraft/World.mood"), "World#tick()V").check());
	}

	@Test
	void takesWhatAHookReadsOnlyAfterItsOwnWrite() throws Exception {
		assertFaults(game().game("World", TICK).platform("World", "public int mood;\npublic void tick() { if (mood == 0) mood = 1; }")
				.seam(List.of("x/Event"), "World#tick()V").check());
	}

	@Test
	void takesAWriteOfTheLibraryOrOfAMixinsShadowOrAccessor() throws Exception {
		String fields = "public int a;\npublic int b;\npublic int c;\npublic int sum() { return a + b + c; }\npublic void tick() { }";
		assertFaults(game().game("World", TICK).platform("World", fields).library("Setup", "static void set(World world) { world.a = 1; }")
				.mixin("WorldMixin", "@Mixin(World.class) abstract class WorldMixin { @Shadow public int b; void set() { b = 1; } }")
				.mixin("WorldAccess", "@Mixin(World.class) interface WorldAccess { @Accessor(\"c\") void setC(int c); }").check());
	}

	@Test
	void anAccessorThatReadsNeedsAWriteToo() throws Exception {
		assertFaults(game().game("World", TICK).platform("World", "public int mood;\npublic void tick() { }")
				.mixin("WorldAccess", "@Mixin(World.class) interface WorldAccess { @Accessor(\"mood\") int mood(); }").check(),
				"m/WorldAccess#mood()I, client and server: reads net/minecraft/World.mood, which nothing writes");
	}

	@Test
	void findsTheFieldThroughAClassBelow() throws Exception {
		assertFaults(game().game("Base", "").game("World", TICK).game("Nether", "").platform("Base", "public int mood;")
				.platform("World", TICK).library("Reader", "static int read(Over over) { return over.mood; }\nstatic class Over extends Base { }")
				.check(),
				"lib/Reader#read(Llib/Reader$Over;)I, client and server: reads net/minecraft/Base.mood, which nothing writes");
	}

	@Test
	void takesAConstantWhichNeedsNoWrite() throws Exception {
		assertFaults(game().game("World", TICK)
				.platform("World", "public static final int LIMIT = 4;\npublic int limit() { return World.LIMIT; }\npublic void tick() { }")
				.check());
	}

	private static final String CAPTURE = "public World$1() { }\npublic World$1(int seen) { this.seen = seen; }\nint seen;\n"
			+ "public int seen() { return seen; }";

	@Test
	void findsACaptureThatOnlyAConstructorOfThePlatformsFills() throws Exception {
		assertFaults(game().game("World$1", "public World$1() { }").platform("World$1", CAPTURE).check(),
				"net/minecraft/World$1#seen()I, client and server: reads net/minecraft/World$1.seen, which nothing writes"
						+ " (net/minecraft/World$1#<init>(I)V would, but nothing calls)");
	}

	@Test
	void takesAConstructorThatAHookCalls() throws Exception {
		assertFaults(game().game("World", TICK).game("World$1", "public World$1() { }").platform("World", "public void tick() { new World$1(1); }")
				.platform("World$1", CAPTURE).certain("World#tick()V").check());
	}

	@Test
	void leavesAFieldOfTheGamesConstructorToTheCheckOfThose() throws Exception {
		assertFaults(game().game("World", "public World() { }")
				.platform("World", "int seen;\npublic World() { }\npublic World(int seen) { this.seen = seen; }\npublic int seen() { return seen; }")
				.check());
	}

	private static final String NAMED = "public final String name;\npublic String name() { return name; }\n";

	@Test
	void findsAFieldOfTheGamesThatAHookOnItsConstructorLeavesEmpty() throws Exception {
		assertFaults(game().game("World", NAMED + "public World(String name) { this.name = name; }")
				.platform("World", NAMED + "public World(String name) { this.name = null; name.length(); }").certain("World#<init>(Ljava/lang/String;)V").check(),
				"net/minecraft/World#<init>(Ljava/lang/String;)V, client and server: leaves net/minecraft/World.name empty,"
						+ " which the game's fills and name()Ljava/lang/String; reads");
	}

	@Test
	void takesWhatTheHookedConstructorFillsThroughAnotherOne() throws Exception {
		assertFaults(game().game("World", NAMED + "public World(String name) { this.name = name; }")
				.platform("World", NAMED + "public World(String name) { this(name, 1); }\npublic World(String name, int size) { this.name = name; }")
				.certain("World#<init>(Ljava/lang/String;)V").check());
	}

	/** Whether a mixin with this body fills what the hook leaves empty: it goes from one constructor to another there. */
	private List<String> emptied(String mixin) throws Exception {
		return emptied("priority = 500", mixin);
	}

	private List<String> emptied(String priority, String mixin) throws Exception {
		String own = NAMED.replace("final ", "");
		return game().game("World", own + "public World(String name) { this.name = name; }\npublic World(int size) { this.name = \"\"; }")
				.platform("World", own + "public World(String name) { this((long) name.length()); }\npublic World(int size) { this.name = \"\"; }"
						+ "\npublic World(long length) { }")
				.certain("World#<init>(Ljava/lang/String;)V", "World#<init>(J)V")
				.mixin("WorldMixin", "@Mixin(value = World.class, " + priority + ") abstract class WorldMixin { @Shadow public String name; " + mixin + " }")
				.check().faults();
	}

	@Test
	void takesTheValueThatAMixinOfOursGivesTheField() throws Exception {
		assertEquals(List.of(), emptied("@Inject(method = \"<init>(Ljava/lang/String;)V\") void fill() { name = \"x\"; }"));
		assertEquals(List.of(), emptied("@Inject(method = \"<init>(J)V\") void fill() { name = \"x\"; }"), "the one it hands over to runs too");
		assertEquals(List.of(), emptied("@Inject(method = \"<init>\") void fill() { set(); } void set() { name = \"x\"; }"));
	}

	@Test
	void aValueThatAMixinGivesElsewhereDoesNotFillTheField() throws Exception {
		assertEquals(1, emptied("@Inject(method = \"<init>(I)V\") void fill() { name = \"x\"; }").size(), "another constructor");
		assertEquals(1, emptied("@Inject(method = \"name()Ljava/lang/String;\") void fill() { name = \"x\"; }").size());
		assertEquals(1, emptied("void fill() { name = \"x\"; }").size());
	}

	/** As Fabric API's mixin into the game's color tables, which reads one at the end of the constructor. */
	@Test
	void aMixinOfOursFillsTheFieldBeforeThoseOfFabricMods() throws Exception {
		assertEquals(List.of("net/minecraft/World#<init>(Ljava/lang/String;)V, client and server: leaves net/minecraft/World.name empty for the mixins"
				+ " of Fabric mods at its end: m/WorldMixin fills it, but has no priority below 1000"),
				emptied("priority = 1000", "@Inject(method = \"<init>\") void fill() { name = \"x\"; }"));
	}

	@Test
	void allowsWhatHasAReason() throws Exception {
		assertFaults(game().game("World", TICK).platform("World", MOOD).check("# It is zero there too.", "net/minecraft/World.mood"));
	}

	@Test
	void failsOnAReasonThatNothingAsksFor() throws Exception {
		assertFaults(game().game("World", TICK).platform("World", TICK).check("net/minecraft/World#mood"),
				"nothing is found for net/minecraft/World#mood: take its line out");
	}

	@Test
	void namesTheClassesOfNestedJarsToo() throws Exception {
		byte[] inner = Files.readAllBytes(Compiled.jar(folder.resolve("inner.jar"), Map.of("a/Inner.class", new byte[0])));
		byte[] other = Files.readAllBytes(Compiled.jar(folder.resolve("other.jar"), Map.of("a/Other.class", new byte[0])));
		Path outer = Compiled.jar(folder.resolve("outer.jar"),
				Map.of("a/Outer.class", new byte[0], "META-INF/jars/inner.jar", inner, "data/other.jar", other));
		assertEquals(Set.of("a/Inner", "a/Outer"), ClassFiles.classNames(List.of(outer)));
	}

	@Test
	void reasonsHoldForTheirVersionsAndTheirForm() {
		UnsoundList list = new UnsoundList(List.of("[26.3-26.4] other/Gone # later only", "lib/"), "26.1.2");
		assertEquals(false, list.allows("net/minecraft/World#tick()V", "other/Gone"));
		assertEquals(true, list.allows("lib/Reader#read()V", "other/Gone"));
		assertEquals(List.of(), list.unused());
		assertThrows(IllegalArgumentException.class, () -> new UnsoundList(List.of("two words"), "26.1.2"));
	}
}
