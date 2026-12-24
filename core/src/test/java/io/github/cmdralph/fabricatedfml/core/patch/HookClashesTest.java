package io.github.cmdralph.fabricatedfml.core.patch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.mixin.MixinLevel;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassBytesSource;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.cache.TranslationCache;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinChecker;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinFixture;
import io.github.cmdralph.fabricatedfml.core.mixin.MixinProblem;
import io.github.cmdralph.fabricatedfml.core.translate.InstalledMods.Installed;

class HookClashesTest {
	private static final String WORLD = "game/World";

	private static final Map<String, byte[]> GAME = MixinFixture.classes("""
			package game;
			public class World {
				public void tick() { step("a"); step("b"); }
				public void save() { step("save"); }
				public void move() { int speed = 1; String how = "walk"; use(speed); step(how); }
				public void turn() { int speed = 1; use(speed); }
				public void spawn() { Runnable r = () -> step("spawn"); r.run(); }
				public void left() { step("left"); }
				public void right() { step("right"); }
				public boolean same(int key) { return key == 1; }
				public void press(int key) { if (allows(key)) { use(key); } }
				public boolean allows(int key) { return true; }
				public void rest() { step("rest"); }
				public void step(String what) { }
				public void use(int what) { }
			}
			""");

	private static final Map<String, byte[]> PLATFORM = MixinFixture.classes("""
			package game;
			public class World {
				public void tick() { step("first"); step("a"); step("b"); }
				public void save() { use(0); step("save"); }
				public void move() { int speed = 1; String how = "walk"; int extra = 2; use(speed); use(extra); step(how); }
				public void turn() { step("turned"); }
				public void spawn() { step("spawned"); }
				public void left() { step("left"); step("also"); }
				public void right() { step("right"); step("also"); }
				public boolean same(int key) { if (key > 5) { step("many"); return key % 2 == 0; } return key < 0 || key == 1; }
				public void press(int key) { if (key == 7 || allows(key) || key == 9) { use(key); } }
				public boolean allows(int key) { return true; }
				public void rest() { step("rest"); }
				public void added() { use(1); }
				public void step(String what) { }
				public void use(int what) { }
			}
			""");

	private static final List<String> HOOKED = List.of("tick()V", "save()V", "move()V", "turn()V", "spawn()V", "left()V", "right()V", "same(I)Z",
			"press(I)V", "added()V");

	private static final String STEP = "target = \"Lgame/World;step(Ljava/lang/String;)V\"";

	@TempDir
	Path folder;

	private static GamePatches patches() {
		byte[] file = TestRecipes.file(GAME.get(WORLD), PLATFORM.get(WORLD), HOOKED);
		String path = ClassRecipes.HOOKS + WORLD + ClassRecipes.SUFFIX;
		return new GamePatches(List.of(path), name -> name.equals(path) ? file : null, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
	}

	private static ClassBytesSource game() {
		return GAME::get;
	}

	/** A Fabric mod whose mixins into the world these are, each a class body. */
	static Installed mod(String name, String... bodies) {
		List<String> sources = new ArrayList<>();
		List<String> mixins = new ArrayList<>();
		for (int i = 0; i < bodies.length; i++) {
			sources.add(MixinFixture.source("@Mixin(World.class)\nabstract class M" + i + " {\n" + bodies[i] + "\n}\n"));
			mixins.add("M" + i);
		}
		sources.add("package game; public class World { public void step(String what) { } }");
		Map<String, byte[]> files = new HashMap<>();
		MixinFixture.classes(sources.toArray(String[]::new)).forEach((type, data) -> files.put(type + ".class", data));
		files.put(name + ".json", ("{\"required\": true, \"package\": \"mod\", \"mixins\": [" + mixins.stream().map(one -> '"' + one + '"')
				.collect(Collectors.joining(",")) + "], \"injectors\": {\"defaultRequire\": 1}}").getBytes(StandardCharsets.UTF_8));
		return new Installed(name, List.of(name + ".json"), null, files::get);
	}

	private static String inject(String method, String at) {
		return "@Inject(method = " + method + ", at = " + at + ") private void h" + Integer.toHexString((method + at).hashCode())
				+ "(CallbackInfo info) { }";
	}

	/** By method, the reason it stays the game's. */
	private static Map<String, String> clashes(Installed... mods) throws IOException {
		Map<String, String> clashes = new LinkedHashMap<>();
		for (HookClashes.Clash clash : HookClashes.find(List.of(mods), game(), patches(), true)) {
			assertEquals(WORLD, clash.type());
			clashes.put(clash.method(), clash.reason());
		}
		return clashes;
	}

	private static void assertClash(Map<String, String> clashes, String method, String reason) {
		assertEquals(Set.of(method), clashes.keySet(), clashes.toString());
		assertTrue(clashes.get(method).contains(reason), clashes.get(method));
	}

	@Test
	void anOrdinalThatWouldCountThePlatformsCall() throws IOException {
		List<HookClashes.Clash> found = HookClashes.find(List.of(mod("sodium",
				inject("\"tick\"", "@At(value = \"INVOKE\", " + STEP + ", ordinal = 1)"))), game(), patches(), true);
		assertEquals(1, found.size(), found.toString());
		assertEquals(new HookClashes.Clash(WORLD, "tick()V", "sodium", "mod/M0", "it would pick other instructions of tick()V"), found.get(0));
	}

	@Test
	void whatStillPicksTheGamesInstructionsKeepsNoHookAway() throws IOException {
		assertEquals(Map.of(), clashes(mod("fine", inject("\"tick\"", "@At(value = \"INVOKE\", " + STEP + ")"), inject("\"save\"", "@At(\"HEAD\")"),
				inject("\"save\"", "@At(\"RETURN\")"), inject("\"tick\"", "@At(\"TAIL\")"), inject("\"rest\"", "@At(\"HEAD\")"))));
	}

	@Test
	void whatThePlatformRewroteIsPickedInItsNewForm() throws IOException {
		String returning = "@ModifyReturnValue(method = \"same\", at = @At(value = \"RETURN\"%s)) private boolean at(boolean same) { return same; }";
		assertEquals(Map.of(), clashes(mod("returns", returning.formatted(""))));
		assertClash(clashes(mod("first", returning.formatted(", ordinal = 0"))), "same(I)Z", "it would pick other instructions");
		String calling = "@WrapOperation(method = \"press\", at = @At(value = \"INVOKE\", target = \"Lgame/World;allows(I)Z\")) "
				+ "private boolean at(World world, int key, Operation<Boolean> original) { return original.call(world, key); }";
		assertEquals(Map.of(), clashes(mod("call", calling)));
	}

	@Test
	void aCallThatIsGone() throws IOException {
		Map<String, String> found = clashes(mod("m", inject("\"spawn\"", "@At(value = \"INVOKE\", target = \"Ljava/lang/Runnable;run()V\")")));
		assertClash(found, "spawn()V", "finds 0");
	}

	@Test
	void aLambdaThatNothingWouldRunAnyMore() throws IOException {
		assertClash(clashes(mod("m", inject("\"lambda$spawn$0\"", "@At(\"HEAD\")"))), "spawn()V", "would no longer be run");
	}

	@Test
	void anOverwriteOfAHookedMethod() throws IOException {
		assertClash(clashes(mod("m", "@Overwrite public void save() { }")), "save()V", "it replaces save()V");
	}

	@Test
	void aMethodTheModAddsItself() throws IOException {
		assertClash(clashes(mod("m", "public void added() { }")), "added()V", "it adds added()V itself");
		assertEquals(Map.of(), clashes(mod("unique", "@Unique private void added() { }")));
	}

	@Test
	void aLocalThatWouldNoLongerBeTheOnlyOneOfItsType() throws IOException {
		String taking = "@Inject(method = \"move\", at = @At(\"RETURN\")) private void at(CallbackInfo info, "
				+ "@com.llamalad7.mixinextras.sugar.Local%s value) { }";
		assertClash(clashes(mod("m", taking.formatted(" int"))), "move()V", "another variable");
		assertEquals(Map.of(), clashes(mod("other", taking.formatted(" String"))));
		assertEquals(Map.of(), clashes(mod("placed", taking.formatted("(index = 1) int"))));
	}

	@Test
	void aLocalThatIsFoundByItsName() throws IOException {
		String taking = "@Inject(method = \"%s\", at = @At(\"RETURN\")) private void at(CallbackInfo info, "
				+ "@com.llamalad7.mixinextras.sugar.Local(name = \"speed\") int value) { }";
		assertEquals(Map.of(), clashes(mod("m", taking.formatted("move"))));
		assertClash(clashes(mod("gone", taking.formatted("turn"))), "turn()V", "a variable it takes by its name");
		String changing = "@ModifyVariable(method = \"%s\", at = @At(\"STORE\"), name = \"speed\") private int at(int speed) { return speed; }";
		assertEquals(Map.of(), clashes(mod("m", changing.formatted("move"))));
		assertClash(clashes(mod("gone", changing.formatted("turn"))), "turn()V", "finds 0");
	}

	/** Loader's dependency overrides change the rules for a mod without changing its jar. */
	@Test
	void whatIsKeptIsNotUsedForAModThatRunsByOtherRules() throws IOException {
		TranslationCache cache = new TranslationCache(folder, true, true);
		Installed mod = mod("m", "@Inject(method = \"tick\", at = @At(value = \"INVOKE:LAST\", shift = At.Shift.AFTER, "
				+ STEP + "), allow = 2) private void at(CallbackInfo info) { }");
		// By the older rules a shifted point takes all it matches.
		Installed old = at(14000, mod);
		assertEquals(Map.of(), FabricEffects.of(cache, "fabric-mods", List.of(mod), game(), ClassBytesSource.EMPTY, patches(), true, () -> { }).kept());
		assertEquals(Map.of(WORLD, Set.of("tick()V")),
				FabricEffects.of(cache, "fabric-mods", List.of(old), game(), ClassBytesSource.EMPTY, patches(), true, () -> { }).kept());
	}

	private static Installed at(int level, Installed mod) {
		return new Installed(mod.name(), mod.mixinConfigs(), mod.tweaker(), mod.files(), level);
	}

	/** Mixin merges the initialisers of all older mods before it looks for what one of them counts in a constructor. */
	@Test
	void whatOneOldModCountsInAConstructorDependsOnWhatTheOthersBring() throws IOException {
		byte[] ours = MixinFixture.classes("""
				package game;
				public class World {
					public World() { step("a"); step("b"); }
					public void step(String what) { }
				}
				""").get(WORLD);
		byte[] theirs = MixinFixture.classes("""
				package game;
				public class World {
					public World() { step("a"); step("b"); step("theirs"); }
					public void step(String what) { }
				}
				""").get(WORLD);
		byte[] file = TestRecipes.file(ours, theirs, List.of("<init>()V"));
		String path = ClassRecipes.HOOKS + WORLD + ClassRecipes.SUFFIX;
		GamePatches patches = new GamePatches(List.of(path), name -> name.equals(path) ? file : null,
				new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		Installed counting = at(MixinLevel.V0_17_0, mod("counting", inject("\"<init>\"", "@At(value = \"INVOKE\", " + STEP + ", ordinal = 1)")));
		Installed bringing = mod("bringing", "{ ((World) (Object) this).step(\"brought\"); }");
		ClassBytesSource game = name -> name.equals(WORLD) ? ours : null;
		assertEquals(List.of(), HookClashes.find(List.of(counting, bringing), game, patches, true));
		List<HookClashes.Clash> found = HookClashes.find(List.of(counting, at(MixinLevel.V0_10_0, bringing)), game, patches, true);
		assertEquals(Map.of(WORLD, Set.of("<init>()V")), HookClashes.kept(found));
		assertEquals("counting", found.get(0).mod());
	}

	@Test
	void aMethodThatTheHooksWouldNoLongerCall() throws IOException {
		byte[] moved = "{\"game/World#rest()V\": [\"game/World#left()V\", \"game/Night#fall()V\"]}".getBytes(StandardCharsets.UTF_8);
		GamePatches patches = new GamePatches(List.of(GamePatches.MOVED), name -> name.equals(GamePatches.MOVED) ? moved : null,
				new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		List<HookClashes.Clash> found = HookClashes.find(List.of(mod("m", inject("\"rest\"", "@At(\"HEAD\")"))), game(), patches, true);
		assertEquals(Map.of("game/World", Set.of("left()V"), "game/Night", Set.of("fall()V")), HookClashes.kept(found));
		assertEquals("it would no longer call game.World#rest, which the mixin changes", found.get(0).reason());
		assertEquals(2, HookClashes.find(List.of(mod("m", "@Overwrite public void rest() { }")), game(), patches, true).size());
		assertEquals(List.of(), HookClashes.find(List.of(mod("m", inject("\"tick\"", "@At(\"HEAD\")"))), game(), patches, true));
		// A handler that finds nothing in the game's version changes nothing there, and may.
		String use = "target = \"Lgame/World;use(I)V\"";
		assertEquals(List.of(), HookClashes.find(List.of(mod("m", "@Inject(method = \"rest\", require = 0, at = @At(value = \"INVOKE\", " + use
				+ ")) private void at(CallbackInfo info) { }")), game(), patches, true));
		assertEquals(2, HookClashes.find(List.of(mod("m", "@Inject(method = \"rest\", require = 0, at = {@At(\"HEAD\"), @At(value = \"INVOKE\", " + use
				+ ")}) private void at(CallbackInfo info) { }")), game(), patches, true).size());
	}

	@Test
	void whatOnlyTwoHooksTogetherBreakKeepsBothAway() throws IOException {
		Map<String, String> found = clashes(mod("m",
				"@Inject(method = {\"left\", \"right\"}, at = @At(value = \"INVOKE\", " + STEP + "), allow = 3) private void at(CallbackInfo info) { }"));
		assertEquals(Set.of("left()V", "right()V"), found.keySet(), found.toString());
	}

	@Test
	void aHandlerWhoseMethodsCantBeToldMayGoIntoAnyHookedOne() throws IOException {
		for (String written : new String[] {"method = {}", "method = \"@Desc(tick)\""}) {
			Map<String, String> found = clashes(mod("m", "@Inject(" + written + ", at = @At(\"HEAD\")) private void at(CallbackInfo info) { }"));
			Set<String> games = new HashSet<>(HOOKED);
			games.remove("added()V");
			assertEquals(games, found.keySet(), written);
			assertEquals("which instructions of tick()V it picks can't be told", found.get("tick()V"), written);
		}
	}

	/** Each look has room of its own for what a mod's mixins add, and one that runs out of it keeps every hook away. */
	@Test
	void whatMixinsAddDoesNotRunOutBetweenLooks() throws IOException {
		Installed mod = mod("m", adding("a", 100), adding("b", 100), "@Overwrite public void save() { }");
		Set<String> kept = HookClashes.kept(HookClashes.find(List.of(mod), game(), patches(), true)).get(WORLD);
		assertEquals(Set.of("save()V"), kept);
	}

	@Test
	void mixinsThatAddMoreThanOneLookTakesKeepEveryHookAway() throws IOException {
		String[] bodies = {adding("a", 120), adding("b", 120), adding("c", 120), adding("d", 120), adding("e", 120),
				inject("\"rest\"", "@At(\"HEAD\")")};
		assertEquals(Set.copyOf(HOOKED), HookClashes.kept(HookClashes.find(List.of(mod("m", bodies)), game(), patches(), true)).get(WORLD));
	}

	/** As many methods with names of 8000 characters, which a mixin adds for its own use. */
	private static String adding(String name, int methods) {
		StringBuilder body = new StringBuilder();
		for (int i = 0; i < methods; i++) body.append("@Unique private void ").append(name).append(i).append("x".repeat(8000)).append("() { }\n");
		return body.toString();
	}

	/** A mod may name any number of configs, and each is read; where that takes too much, mixins are left unread. */
	@Test
	void mixinsThatAreTooMuchToReadKeepEveryHookAway() throws IOException {
		Installed mod = mod("m", "@Overwrite public void save() { }");
		String config = mod.mixinConfigs().get(0);
		byte[] padded = (new String(mod.files().apply(config), StandardCharsets.UTF_8) + " ".repeat(1_000_000)).getBytes(StandardCharsets.UTF_8);
		List<String> configs = IntStream.range(0, 70).mapToObj(i -> i + ".json").toList();
		Installed large = new Installed("m", configs, null, name -> name.endsWith(".json") ? padded : mod.files().apply(name));
		assertEquals(Set.copyOf(HOOKED), HookClashes.kept(HookClashes.find(List.of(large), game(), patches(), true)).get(WORLD));
	}

	/** One that is too large or too strange to be read says nothing of the classes it goes into. */
	@Test
	void aMixinThatIsNotReadKeepsEveryHookAway() throws IOException {
		for (String body : new String[] {adding("a", 150), "public void " + "x".repeat(9000) + "() { }"}) {
			Installed mod = mod("m", body);
			assertEquals(Set.copyOf(HOOKED), HookClashes.kept(HookClashes.find(List.of(mod), game(), patches(), true)).get(WORLD));
		}
	}

	/** However little of a mod's mixins could be looked through, it ends, and no hook is taken to be safe. */
	@Test
	void mixinsThatTakeTooMuchToLookThroughKeepEveryHookAway() throws IOException {
		Installed mod = mod("m", inject("\"tick\"", "@At(value = \"INVOKE\", " + STEP + ")"), "@Overwrite public void save() { }");
		for (long work : new long[] {0, 10, 100, 300, 1000, 3000}) {
			Set<String> kept = assertTimeoutPreemptively(Duration.ofSeconds(30),
					() -> HookClashes.kept(HookClashes.find(List.of(mod), game(), ClassBytesSource.EMPTY, patches(), true, work))
							.getOrDefault(WORLD, Set.of()), "work " + work);
			assertTrue(kept.contains("save()V"), work + ": " + kept);
		}
		assertEquals(Set.copyOf(HOOKED), HookClashes.kept(HookClashes.find(List.of(mod), game(), ClassBytesSource.EMPTY, patches(), true, 10)).get(WORLD));
	}

	@Test
	void eachModIsToldApartAndAClassWithoutHooksIsNotLookedAt() throws IOException {
		Installed overwriting = mod("a", "@Overwrite public void save() { }");
		Installed elsewhere = new Installed("b", List.of("b.json"), null, mod("b", "@Overwrite public void rest() { }").files());
		List<HookClashes.Clash> found = HookClashes.find(List.of(elsewhere, overwriting, mod("c", "@Overwrite public void save() { }")), game(),
				patches(), true);
		assertEquals(List.of("a", "c"), found.stream().map(HookClashes.Clash::mod).toList());
		assertEquals(Map.of(WORLD, Set.of("save()V")), HookClashes.kept(found));
		assertEquals(List.of(), HookClashes.find(List.of(overwriting), game(), new GamePatches(List.of(), name -> null,
				new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of())), true));
	}

	@Test
	void aModOfThePlatformMeetsAMethodThatStaysAsTheGameHasIt() throws IOException {
		Installed neoforge = mod("n", inject("\"tick\"", "@At(value = \"INVOKE\", " + STEP + ", ordinal = 2)"));
		assertEquals(List.of(), problems(neoforge, Map.of()));
		List<MixinProblem> kept = problems(neoforge, Map.of(WORLD, Set.of("tick()V")));
		assertEquals(1, kept.stream().filter(MixinProblem::broken).count(), kept.toString());
	}

	private static List<MixinProblem> problems(Installed mod, Map<String, Set<String>> kept) {
		ClassBytesSource patched = patches().over(game(), kept);
		MixinChecker checker = new MixinChecker(new ClassIndex(patched), name -> mod.files().apply(name + ".class"), name -> false, true);
		return checker.check("n.json", mod.files().apply("n.json"), mod.files()).problems();
	}

	@Test
	void whatReliesOnAHookThatStaysAwayStaysAwayTooAlsoInWhatIsKept() throws IOException {
		byte[] file = TestRecipes.file(GAME.get(WORLD), PLATFORM.get(WORLD), HOOKED);
		byte[] needs = "{\"game/World#tick()V\": [[\"game/World#save()V\"]]}".getBytes(StandardCharsets.UTF_8);
		String path = ClassRecipes.HOOKS + WORLD + ClassRecipes.SUFFIX;
		GamePatches patches = new GamePatches(List.of(path, GamePatches.NEEDS),
				name -> name.equals(path) ? file : name.equals(GamePatches.NEEDS) ? needs : null,
				new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		TranslationCache cache = new TranslationCache(folder, true, true);
		List<Installed> mods = List.of(mod("m", "@Overwrite public void save() { }"));

		FabricEffects found = FabricEffects.of(cache, "fabric-mods-needs", mods, game(), ClassBytesSource.EMPTY, patches, true, () -> { });
		assertEquals(Map.of(WORLD, Set.of("save()V", "tick()V")), found.kept());
		assertEquals("it relies on game.World#save, which stays the game's", found.clashes().get(1).reason());
		assertEquals(found, FabricEffects.of(cache, "fabric-mods-needs", mods, game(), ClassBytesSource.EMPTY, patches, true, () -> { }));
	}

	@Test
	void whatTheFabricModsDoIsOnlyFoundAnewUnderAnotherName() throws IOException {
		TranslationCache cache = new TranslationCache(folder, true, true);
		List<Installed> mods = List.of(mod("m", "@Overwrite public void save() { }", "public void more() { }"));
		FabricEffects first = FabricEffects.of(cache, "fabric-mods-1", mods, game(), ClassBytesSource.EMPTY, patches(), true, () -> { });
		assertEquals(Map.of(WORLD, Set.of("save()V")), first.kept());
		assertTrue(first.additions().get(WORLD).contains("more()V"), first.additions().toString());
		ClassBytesSource untouchable = name -> {
			throw new AssertionError("read " + name);
		};
		GamePatches none = new GamePatches(List.of(), name -> {
			throw new AssertionError("read " + name);
		}, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		assertEquals(first, FabricEffects.of(cache, "fabric-mods-1", mods, untouchable, untouchable, none, true, () -> { }));
		assertEquals(Map.of(), FabricEffects.of(cache, "fabric-mods-2", List.of(), game(), ClassBytesSource.EMPTY, patches(), true, () -> { }).kept());
	}

	@Test
	void nothingIsKeptOfALookThatCouldNotReadEverything() throws IOException {
		TranslationCache cache = new TranslationCache(folder, true, true);
		List<Installed> mods = List.of(mod("m", "@Overwrite public void save() { }"));
		try {
			FabricEffects.of(cache, "fabric-mods-3", mods, game(), ClassBytesSource.EMPTY, patches(), true, () -> {
				throw new IOException("the disk failed");
			});
		} catch (IOException e) {
			assertEquals("the disk failed", e.getMessage());
		}
		assertTrue(cache.lookup("fabric-mods-3").isEmpty());
	}

	/**
	 * Fabric API's configs ask for {@code @Overwrite}, so a class to which NeoForge and one of its mixins both add a method
	 * failed to load.
	 */
	@Test
	void whatAModsMixinBringsIsNotAddedToo() throws IOException {
		String path = ClassRecipes.MEMBERS + WORLD + ClassRecipes.SUFFIX;
		byte[] file = TestRecipes.file(GAME.get(WORLD), PLATFORM.get(WORLD), List.of("added()V", "allows(I)Z"));
		GamePatches patches = new GamePatches(List.of(path), name -> name.equals(path) ? file : null,
				new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		Installed asks = asking(mod("fabric-api", "public void added() { } @Unique private boolean allows(int key) { return true; }"));
		Installed invokes = asking(mod("invoker", "@Invoker(\"allows\") public abstract boolean allows(int key);"));
		Installed plain = mod("plain", "public void added() { }");

		assertEquals(Map.of(WORLD, Set.of("added()V")), HookClashes.brought(List.of(asks), game(), ClassBytesSource.EMPTY, patches, true));
		assertEquals(Map.of(WORLD, Set.of("allows(I)Z")), HookClashes.brought(List.of(invokes), game(), ClassBytesSource.EMPTY, patches, true));
		assertEquals(Map.of(), HookClashes.brought(List.of(plain), game(), ClassBytesSource.EMPTY, patches, true),
				"Mixin puts its method in the place of the platform's");

		TranslationCache cache = new TranslationCache(folder, true, true);
		FabricEffects effects = FabricEffects.of(cache, "fabric-mods-brought", List.of(asks), game(), ClassBytesSource.EMPTY, patches, true, () -> { });
		assertEquals(effects, FabricEffects.of(cache, "fabric-mods-brought", List.of(asks), game(), ClassBytesSource.EMPTY, patches, true, () -> { }));
		assertEquals(List.of(), effects.clashes(), "nothing is lost by it");
		GamePatches left = patches.without(effects.brought());
		byte[] world = left.patch(WORLD, GAME.get(WORLD), method -> true).bytes();
		Set<String> methods = TestRecipes.node(world).methods.stream().map(method -> method.name).collect(Collectors.toSet());
		assertTrue(methods.contains("allows"), methods.toString());
		assertFalse(methods.contains("added"), methods.toString());
	}

	/** A plugin may skip the mixin, and then the class has neither method: that can't be told here, so it is said. */
	@Test
	void whatAConfigsPluginMaySkipIsSaidToBeLeftOut() throws IOException {
		GamePatches patches = added();
		Installed plugged = with(asking(mod("plugged", "public void added() { }")), "\"plugin\": \"mod.Plugin\"");

		FabricEffects effects = FabricEffects.of(new TranslationCache(folder, true, true), "fabric-mods", List.of(plugged), game(),
				ClassBytesSource.EMPTY, patches, true, () -> { });
		assertEquals(Map.of(WORLD, Set.of("added()V")), effects.brought(), "the plugin may not skip it, so it has to stay out");
		assertEquals(List.of(new HookClashes.Clash(WORLD, "added()V", "plugged", "mod/M0",
				"the config's plugin may skip the mixin, and the platform's is left out all the same")), effects.clashes());
	}

	/** Where an interface is takes the mods' classes to tell: a mixin whose interface isn't there is left out. */
	@Test
	void whatAMixinWithAnInterfaceOfItsModWritesIsNotAddedToo() throws IOException {
		TranslationCache cache = new TranslationCache(folder, true, true);
		Installed own = asking(implementing("own", OWN, "", "public void own$added() { }"));
		FabricEffects effects = FabricEffects.of(cache, "fabric-mods-own", List.of(own), game(), own(own), added(), true, () -> { });
		assertEquals(Map.of(WORLD, Set.of("added()V")), effects.brought());
	}

	@Test
	void theInjectorsOfAMixinWithAnInterfaceOfItsModAreLookedAt() throws IOException {
		TranslationCache cache = new TranslationCache(folder, true, true);
		String counting = inject("\"tick\"", "@At(value = \"INVOKE\", " + STEP + ", ordinal = 1)");
		Installed plain = implementing("sodium", "", "implements own.Own", counting);
		Installed soft = implementing("sodium", OWN, "", counting);
		List<HookClashes.Clash> expected = List.of(new HookClashes.Clash(WORLD, "tick()V", "sodium", "mod/M0",
				"it would pick other instructions of tick()V"));
		assertEquals(expected, FabricEffects.of(cache, "fabric-mods-plain", List.of(plain), game(), own(plain), patches(), true, () -> { }).clashes());
		assertEquals(expected, FabricEffects.of(cache, "fabric-mods-soft", List.of(soft), game(), own(soft), patches(), true, () -> { }).clashes());
	}

	private static final String OWN = "@Implements(@Interface(iface = own.Own.class, prefix = \"own$\"))";

	/** A mod with the interface {@code own.Own}, which its mixin gives the world in one of the two ways. */
	private static Installed implementing(String name, String annotation, String implemented, String body) {
		Map<String, byte[]> files = new HashMap<>();
		MixinFixture.classes(MixinFixture.source("@Mixin(World.class)\n" + annotation + "\nabstract class M0 " + implemented + " {\n" + body + "\n}\n"),
				"package game; public class World { public void step(String what) { } }", "package own; public interface Own { void added(); }")
				.forEach((type, data) -> files.put(type + ".class", data));
		files.put(name + ".json", "{\"required\": true, \"package\": \"mod\", \"mixins\": [\"M0\"], \"injectors\": {\"defaultRequire\": 1}}"
				.getBytes(StandardCharsets.UTF_8));
		return new Installed(name, List.of(name + ".json"), null, files::get);
	}

	/** The classes of such a mod that the game doesn't have. */
	private static ClassBytesSource own(Installed mod) {
		return name -> name.startsWith("own/") ? mod.files().apply(name + ".class") : null;
	}

	/** Fabric Loader reads the plain files of a jar; Mixin is given the copies for its version of Java. */
	@Test
	void theMixinsThatJavaGivesAreTheOnesLookedAt() throws IOException {
		assertClash(clashes(newer(mod("m", ""), mod("m", "@Overwrite public void save() { }"))), "save()V", "it replaces save()V");
		Installed adds = newer(asking(mod("m", "")), asking(mod("m", "public void added() { }")));
		assertEquals(Map.of(WORLD, Set.of("added()V")), HookClashes.brought(List.of(adds), game(), ClassBytesSource.EMPTY, added(), true));
	}

	/** A mod that Fabric Loader reads as the first and Java gives as the second. */
	private static Installed newer(Installed read, Installed given) {
		return new Installed(read.name(), read.mixinConfigs(), read.tweaker(), read.files(), MixinLevel.LATEST, given.files());
	}

	/** Mixin leaves a mixin out whose superclass its target doesn't have. */
	@Test
	void whatAMixinThatIsLeftOutWritesStaysThePlatforms() throws IOException {
		Installed asks = asking(mod("stranger", "public void added() { }"));
		byte[] extending = MixinFixture.classes(MixinFixture.source("@Mixin(World.class)\nabstract class M0 extends game.Other {\n"
				+ "public void added() { }\n}\n"), "package game; public class World { }", "package game; public class Other { }").get("mod/M0");
		Installed stranger = new Installed(asks.name(), asks.mixinConfigs(), null,
				name -> name.equals("mod/M0.class") ? extending : asks.files().apply(name));
		assertEquals(Map.of(), HookClashes.brought(List.of(stranger), game(), ClassBytesSource.EMPTY, added(), true));
	}

	/** A library that adds the method {@code added} to the world. */
	private static GamePatches added() {
		byte[] members = TestRecipes.file(GAME.get(WORLD), PLATFORM.get(WORLD), List.of("added()V"));
		String path = ClassRecipes.MEMBERS + WORLD + ClassRecipes.SUFFIX;
		return new GamePatches(List.of(path), name -> name.equals(path) ? members : null,
				new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
	}

	/** The mod with a config as Fabric API's. */
	private static Installed asking(Installed mod) {
		return with(mod, "\"overwrites\": {\"requireAnnotations\": true}");
	}

	/** The mod with this in its config too. */
	private static Installed with(Installed mod, String setting) {
		String config = mod.mixinConfigs().get(0);
		String text = new String(mod.files().apply(config), StandardCharsets.UTF_8).replaceFirst("\\{", "{" + setting + ", ");
		return new Installed(mod.name(), mod.mixinConfigs(), null, name -> name.equals(config) ? text.getBytes(StandardCharsets.UTF_8) : mod.files().apply(name));
	}
}
