package io.github.cmdralph.fabricatedfml.tools.seams;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.tools.Main;

class HookseamsTest {
	private static final String WORLD = "net/minecraft/World";
	private static final String API = "net/neoforged/neoforge/";
	private static final String STATE = API + "common/State";

	/** The listed methods of the fixture's World, with their kinds. */
	private static final Map<String, String> METHODS = methods();

	@TempDir
	static Path folder;

	private static Path vanilla;
	private static Path patched;
	private static Path platform;
	private static Path listing;
	private static Map<String, Object> result;

	private static Map<String, String> methods() {
		Map<String, String> methods = new LinkedHashMap<>();
		for (String method : List.of("write()V", "read()Ljava/lang/String;", "follow()I", "plain()I", "helper()V", "push()V", "pop()V",
				"cacheFill()V", "cacheUse()V", "markOne()V", "markTwo()V", "enter()V", "leave()V", "set()V", "record()V", "lookup()V",
				"count()V", "both()V", "onlyA()V", "deepen()V", "load()V", "heard()V", "marked()V", "tagged()V", "configured()V", "receive()V", "menu()V",
				"slide(Lnet/minecraft/Block;)V", "slideFar(Lnet/minecraft/Block;)V", "shear(Ljava/lang/Object;)V",
				"spawn(Ljava/lang/Object;)V", "thing()V", "managed()V", "command()V", "loot()V", "capture()V", "change()V", "drop(Lnet/minecraft/Block;)V", "make()V",
				"makeOther()V", "use()V", "climate(Lnet/minecraft/world/level/biome/Biome;)V",
				"climateTold(Lnet/minecraft/world/level/biome/Biome;)V", "climateAndMore(Lnet/minecraft/world/level/biome/Biome;)V", "dispatch()V",
				"layers()V", "states()Ljava/lang/Object;", "unasked()Ljava/lang/Object;", "tickOwn(Ljava/lang/Object;)V", "guardOwn(Ljava/lang/Object;)V", "handleOwn(Ljava/lang/Object;)V", "workOwn(Ljava/lang/Object;)V", "napOther(Ljava/lang/Object;)V", "sleepOther(Ljava/lang/Object;)V", "conditional()V",
				"doze(Ljava/lang/Object;)V", "kept()Ljava/lang/Object;")) {
			methods.put(method, "changed");
		}
		methods.put("extra()V", "added");
		methods.put("open()V", "added");
		methods.put("fillMade()V", "added");
		return methods;
	}

	@BeforeAll
	static void run() throws Exception {
		vanilla = Compiled.jar(folder.resolve("vanilla.jar"), HookGame.vanillaJar());
		patched = Compiled.jar(folder.resolve("patched.jar"), HookGame.patchedJar());
		Map<String, byte[]> own = new LinkedHashMap<>(HookGame.platformJar());
		own.put("data/neoforge/recipe/own.json", "{\"neoforge:conditions\": []}".getBytes(StandardCharsets.UTF_8));
		platform = Compiled.jar(folder.resolve("platform.jar"), own);
		listing = listing("listing", new ArrayList<>(METHODS.keySet()));
		result = build(listing, "hooks");
	}

	private static Path listing(String name, List<String> order) throws IOException {
		List<Map<String, Object>> methods = order.stream().map(method -> Map.<String, Object>of("method", method, "kind", METHODS.get(method)))
				.toList();
		return Files.writeString(folder.resolve(name + ".json"),
				Json.write(Map.of("classes", List.of(Map.of("class", WORLD, "side", "common", "methods", methods))), false));
	}

	private static String[] arguments(Path listed, String name, String... more) {
		List<String> arguments = new ArrayList<>(List.of("hookseams", "--vanilla", vanilla.toString(), "--patched", patched.toString(),
				"--platform", platform.toString(), "--listing", listed.toString(), "--out", folder.resolve(name + "-out.json").toString()));
		arguments.addAll(List.of(more));
		return arguments.toArray(String[]::new);
	}

	private static Map<String, Object> build(Path listed, String name, String... more) throws Exception {
		Main.main(arguments(listed, name, more));
		return Json.parseObject(Files.readString(folder.resolve(name + "-out.json")));
	}

	private static List<String> triggers() {
		return Json.asList(result.get("triggers")).stream().map(String.class::cast).toList();
	}

	private static List<Map<?, ?>> seams() {
		List<Map<?, ?>> seams = new ArrayList<>();
		Json.asList(result.get("seams")).forEach(one -> seams.add((Map<?, ?>) one));
		return seams;
	}

	private static List<String> triggersOf(Map<?, ?> seam) {
		return Json.asList(seam.get("triggers")).stream().map(place -> triggers().get(((Number) place).intValue())).toList();
	}

	private static Set<String> methodsOf(Map<?, ?> seam) {
		Set<String> methods = new TreeSet<>();
		((Map<?, ?>) seam.get("methods")).forEach((owner, listed) -> {
			assertEquals(WORLD, owner);
			Json.asList(listed).forEach(method -> methods.add(((String) method).substring(0, ((String) method).indexOf('('))));
		});
		return methods;
	}

	/** The methods loaded when the mods hit these triggers, as the launch chooses them. */
	private static Set<String> loaded(String... hit) {
		Set<String> loaded = new TreeSet<>();
		for (Map<?, ?> seam : seams()) {
			List<String> own = triggersOf(seam);
			if (own.isEmpty() || List.of(hit).stream().anyMatch(own::contains)) loaded.addAll(methodsOf(seam));
		}
		return loaded;
	}

	/** What the triggers add to what is always there. */
	private static Set<String> added(String... hit) {
		Set<String> added = loaded(hit);
		added.removeAll(loaded());
		return added;
	}

	private static String event(String name) {
		return API + "event/" + name + "Event";
	}

	private static Set<String> triggersLoading(String method) {
		Set<String> triggers = new TreeSet<>();
		seams().stream().filter(seam -> methodsOf(seam).contains(method)).forEach(seam -> triggers.addAll(triggersOf(seam)));
		return triggers;
	}

	@Test
	void putsEveryListedMethodInASeam() {
		Set<String> every = new TreeSet<>();
		seams().forEach(seam -> every.addAll(methodsOf(seam)));
		Set<String> listed = new TreeSet<>();
		METHODS.keySet().forEach(method -> listed.add(method.substring(0, method.indexOf('('))));
		assertEquals(listed, every);
	}

	@Test
	void loadsWhatWritesTheStateAHookReadsAndWhatReadsWhatItWrites() {
		assertEquals(Set.of("follow", "read", "write"), added(event("Read")));
		assertEquals(Set.of("follow", "read", "write"), added(event("Write")));
	}

	@Test
	void loadsEveryHookThatFillsWhatAReaderReadsAlsoThroughAnAddedMethod() {
		assertEquals(Set.of("fillMade", "make", "makeOther", "use"), added(event("Use")));
		assertEquals(Set.of("fillMade", "make", "makeOther", "use"), added(event("Make")), "who fills it brings who reads it");
	}

	/** The platform asks a getter at launch where the game read a field, which its biome modifiers change. */
	@Test
	void loadsAHookThatAsksForWhatModifiersChangeOnlyForAModThatHasModifiers() {
		Set<String> modifiers = Set.of("file:data/neoforge/biome_modifier", API + "common/world/BiomeModifier",
				API + "common/world/ModifiableBiomeInfo");
		assertEquals(modifiers, triggersLoading("climate"));
		assertFalse(loaded().contains("climate"));
		assertTrue(triggersLoading("climateTold").containsAll(modifiers), triggersLoading("climateTold").toString());
		assertTrue(added(event("Climate")).contains("climateTold"), added(event("Climate")).toString());
		// What else it does can't be told, so it stays.
		assertTrue(loaded().contains("climateAndMore"), loaded().toString());
	}

	/** A class that only posts events in many places manages nothing: a call to it asks for nothing a mod registers. */
	@Test
	void aClassThatPostsOtherEventsAsWellIsNoManagerUnlessItKeepsWhatIsRegistered() {
		assertTrue(loaded().contains("dispatch"), loaded().toString());
		assertEquals(Set.of(), triggersLoading("dispatch"));
		// A mixin into what it calls is all else that asks for it.
		String called = "@" + API + "common/Layers";
		assertEquals(Set.of(called, called + ".size", event("RegisterLayers")), triggersLoading("layers"));
	}

	@Test
	void putsAHookThatNothingTellsAboutWithTheOneItNeeds() {
		assertTrue(added(event("Write")).contains("follow"), added(event("Write")).toString());
		assertFalse(loaded().contains("follow"));
	}

	@Test
	void alwaysLoadsWhatNothingTellsAboutAndWhatModsMayCall() {
		assertTrue(loaded().containsAll(List.of("plain", "open")), loaded().toString());
	}

	@Test
	void loadsAPrivateHelperOnlyWithItsCaller() {
		assertEquals(Set.of("extra", "helper"), added(event("Helper")));
		assertFalse(loaded().contains("extra"));
	}

	@Test
	void joinsHooksThatChangeTheSameCollection() {
		assertEquals(Set.of("pop", "push"), added(event("Push")));
		assertEquals(Set.of("pop", "push"), added(event("Pop")));
	}

	@Test
	void followsACollectionThroughAVariableButNotIntoAnotherList() {
		// What fills the collection is loaded with everything that reads it, so each of these brings the others.
		for (String name : List.of("Lookup", "Count", "Record")) {
			assertEquals(Set.of("count", "lookup", "record"), added(event(name)), name);
		}
	}

	@Test
	void joinsAFlagSetForAWhileWithWhatReadsItBothWays() {
		assertEquals(Set.of("capture", "change"), added(event("Capture")));
		assertEquals(Set.of("capture", "change"), added(event("Change")));
	}

	@Test
	void joinsNothingByACacheAConstantOrACounter() {
		assertEquals(Set.of("cacheFill"), added(event("CacheFill")));
		assertEquals(Set.of("markOne"), added(event("MarkOne")));
		assertEquals(Set.of("enter"), added(event("Enter")));
		assertEquals(Set.of("leave"), added(event("Leave")));
	}

	@Test
	void loadsTheWriterForAModThatReadsThePlatformsState() {
		assertTrue(added(STATE + ".current").contains("set"), added(STATE + ".current").toString());
	}

	@Test
	void loadsTheHookOfAnAddedPublicFieldForAModThatUsesIt() {
		assertTrue(added(WORLD + ".depth").contains("deepen"), triggers().toString());
	}

	/** The game's own version of the hook finds nothing in an object made that way. */
	@Test
	void loadsTheHooksThatReadWhatAnAddedConstructorStoresForAModThatCallsIt() {
		assertEquals(Set.of("kept"), added(WORLD + ".<init>(Ljava/util/function/Supplier;)V"));
		assertEquals(Set.of(WORLD + ".<init>(Ljava/util/function/Supplier;)V"), triggersLoading("kept"));
	}

	@Test
	void loadsAMethodOfTwoFeaturesWithEitherWithoutJoiningThem() {
		assertEquals(Set.of("both"), added(event("B")));
		assertEquals(Set.of("both", "onlyA"), added(event("A")));
	}

	@Test
	void namesTheEventsAboveAndBelowButNotTheBussOwn() {
		for (String name : List.of("Load", "ChunkLoad", "World")) assertEquals(Set.of("load"), added(event(name)), name);
		assertFalse(triggers().contains("net/neoforged/bus/api/Event"));
	}

	@Test
	void alwaysLoadsWhatHasToBeThereWithWhatThatNeeds() throws Exception {
		List<Map<String, Object>> methods = METHODS.entrySet().stream().map(method -> Map.<String, Object>of("method", method.getKey(), "kind",
				method.getValue(), "required", method.getKey().startsWith("read(") || method.getKey().equals("use()V"))).toList();
		Path listed = Files.writeString(folder.resolve("required.json"),
				Json.write(Map.of("classes", List.of(Map.of("class", WORLD, "side", "common", "methods", methods))), false));
		Map<String, Object> seamed = build(listed, "required");

		Set<String> always = new TreeSet<>();
		for (Object one : Json.asList(seamed.get("seams"))) {
			Map<?, ?> seam = (Map<?, ?>) one;
			if (Json.asList(seam.get("triggers")).isEmpty()) always.addAll(methodsOf(seam));
		}
		// Only a trigger loads it otherwise, and what it reads is written by the other.
		assertFalse(loaded().contains("read"));
		assertTrue(always.containsAll(List.of("read", "write")), always.toString());
		assertTrue(always.containsAll(List.of("use", "fillMade", "make", "makeOther")), "also what fills it through an added method: " + always);
	}

	@Test
	void alwaysLoadsWhatNoModCanBeSeenToNeed() {
		// A tag a data file fills, the platform's network, and its own button to what mods registered.
		assertTrue(loaded().containsAll(List.of("tagged", "receive", "menu")), loaded().toString());
	}

	/** The platform is there whenever a mod is, and asks like one: with what it makes in the code that runs, and with its files. */
	@Test
	void alwaysLoadsWhatThePlatformNeedsItself() {
		assertTrue(loaded().containsAll(List.of("tickOwn", "guardOwn")), "a lambda and an object of a class: " + loaded());
		assertTrue(loaded().contains("conditional"), "one of its data files: " + loaded());
		assertFalse(loaded().contains("sleepOther"), "only code that nothing always there leads to makes one");
		assertTrue(added("sleep(Lnet/minecraft/World;)V").contains("sleepOther"));
		assertTrue(added(API + "common/Dozer").containsAll(List.of("doze", "sleepOther")), "with the hook whose code makes one: "
				+ added(API + "common/Dozer"));
	}

	/** A method of plain Java types says nothing of a mod's class, but the platform's own is known by its interface. */
	@Test
	void alwaysLoadsWhatRunsThePlatformsOwnObjectsByAnyMethod() {
		assertTrue(loaded().containsAll(List.of("handleOwn", "workOwn")), "an object of a class and a lambda: " + loaded());
		assertFalse(loaded().contains("napOther"), "nothing makes one");
		assertFalse(added("handle()V").contains("handleOwn") || added("nap()V").contains("napOther"), "too many mods have one like it");
	}

	/** What the platform later tests an object of the game's for has to be true of all of them, whoever asks it to look. */
	@Test
	void alwaysLoadsWhatMakesAnObjectThatThePlatformTellsByItsClass() {
		assertTrue(loaded().contains("states"), loaded().toString());
		assertFalse(loaded().contains("unasked"), "only the class itself asks: " + triggersLoading("unasked"));
	}

	@Test
	void takesNoTriggerFromThePlatformsOwnSettings() {
		assertTrue(loaded().contains("configured"));
		assertTrue(triggers().stream().noneMatch(trigger -> trigger.contains("Config")), triggers().toString());
	}

	@Test
	void namesAnOverrideByItsSignatureAndTheGameClassThatHasOne() {
		String signature = "getFriction(Lnet/minecraft/World;)F";
		assertTrue(added(signature).containsAll(List.of("slide", "slideFar")), "also three calls away: " + added(signature));
		assertTrue(added(signature).contains("drop"), "asked by an event as it is made: " + added(signature));
		assertEquals(Set.of("drop", "slide", "slideFar"), added("net/minecraft/Slime.<init>"));
		assertFalse(triggers().contains("net/minecraft/Slime"), "naming the class alone says nothing");
		assertEquals(Set.of("drop", "slide", "slideFar"), added(API + "common/FakeBlock"), "the platform's own is only there for mods");
		assertEquals(Set.of("drop", "slide", "slideFar"), added(API + "common/FakeBlockFactory"), "which may get it without naming it");
	}

	@Test
	void findsAModsClassBehindAnInterfaceAndATypeTest() {
		assertTrue(added("shear(Lnet/minecraft/World;)V").contains("shear"), triggers().toString());
		assertTrue(added(API + "common/Shearable").contains("shear"));
		assertFalse(triggers().contains("size()I"), "too many classes have such a method");
		assertTrue(added(API + "common/Extra").contains("spawn"), "tested in what the hook calls");
	}

	@Test
	void loadsAReadOfARegistryForAModThatFillsIt() {
		assertTrue(added(event("RegisterThings")).contains("thing"), "filled by the event's own method");
		assertTrue(added(API + "common/Things.keep").contains("thing"), "or by a public method");
		assertTrue(added(event("RegisterManaged")).contains("managed"), "a call to the manager of one registry");
		assertTrue(added(event("Commands")).contains("command"), "a field set where the event is made");
	}

	@Test
	void alwaysLoadsWhatPostsAnEventThePlatformListensTo() {
		assertTrue(loaded().containsAll(List.of("heard", "marked")), loaded().toString());
	}

	@Test
	void namesTheDataFilesThatFillWhatAHookReads() {
		assertEquals(Set.of("loot"), added("file:data/loot_modifiers"));
	}

	@Test
	void namesTheFilesThatAMethodReadsWithoutAskingThePlatform() throws Exception {
		String method = "readPackMetadata()I";
		Path listing = Files.writeString(folder.resolve("pack.json"),
				Json.write(Map.of("classes", List.of(Map.of("class", "net/minecraft/server/packs/repository/Pack", "side", "common",
						"methods", List.of(Map.of("method", method, "kind", "changed"))))), false));

		Map<String, Object> built = build(listing, "pack");

		assertEquals(List.of("file:pack.mcmeta#neoforge:overlays"), built.get("triggers"));
		assertEquals(List.of("data:pack_overlays"), Json.asList(built.get("seams")).stream().map(seam -> ((Map<?, ?>) seam).get("id")).toList());
	}

	@Test
	void writesEachTriggerOnceAndSortsEverything() throws Exception {
		assertEquals(triggers().stream().sorted().distinct().toList(), triggers());
		assertTrue(triggersLoading("write").contains(event("Write")));
		List<String> ids = seams().stream().map(seam -> (String) seam.get("id")).toList();
		assertEquals(ids.stream().sorted().distinct().toList(), ids);
		assertEquals(1, seams().stream().filter(seam -> triggersOf(seam).isEmpty()).count(), "one seam is always there");

		List<String> reversed = new ArrayList<>(METHODS.keySet());
		Collections.reverse(reversed);
		build(listing("reversed", reversed), "again");
		assertArrayEquals(Files.readAllBytes(folder.resolve("hooks-out.json")), Files.readAllBytes(folder.resolve("again-out.json")));
	}

	@Test
	void reportsWhatEachModLoads() throws Exception {
		Path hears = mod("hears", "package mod; public class hears { void on(net.neoforged.neoforge.event.BEvent e) {} }");
		Path mixes = Compiled.jar(folder.resolve("mixes.jar"), HookGame.against(Map.of(
				"org/spongepowered/asm/mixin/Mixin", "package org.spongepowered.asm.mixin; public @interface Mixin { String[] targets(); }",
				"mod/Mixes", "package mod; @org.spongepowered.asm.mixin.Mixin(targets = \"net.minecraft.World\") public class Mixes {}")));
		Path makes = mod("makes", "package mod; public class makes { Object o = new net.minecraft.World(() -> 1); }");
		Path makesPlain = mod("makesPlain", "package mod; public class makesPlain { Object o = new net.minecraft.World(\"x\"); }");
		Path data = Compiled.jar(folder.resolve("data.jar"), Map.of("data/m/loot_modifiers/a.json", "{}".getBytes(StandardCharsets.UTF_8)));
		Path core = Compiled.jar(folder.resolve("core.jar"), Map.of("META-INF/services/example.Coremod", new byte[0]));
		Path config = Files.writeString(folder.resolve("unsupported.json"),
				"{\"unsupported\": {\"META-INF/services/example.Coremod\": \"it changes classes\"}}");
		Path report = folder.resolve("report.txt");

		build(listing, "measured", "--mods", String.join(",", hears.toString(), makes.toString(), makesPlain.toString(), mixes.toString(), data.toString(), core.toString()),
				"--report", report.toString(), "--config", config.toString());

		List<String> lines = Files.readAllLines(report);
		int always = loaded().size();
		assertTrue(lines.contains("%d\t%d\thears.jar".formatted(2, always + 1)), lines.toString());
		assertTrue(lines.contains("%d\t%d\tmakes.jar".formatted(2, always + 1)), lines.toString());
		assertTrue(lines.contains("%d\t%d\tmakesPlain.jar".formatted(1, always)), lines.toString());
		assertTrue(lines.contains("%d\t%d\tdata.jar".formatted(2, always + 1)), lines.toString());
		// A mixin into a class loads every seam with a method of it: here all of them.
		assertTrue(lines.contains("%d\t%d\tmixes.jar".formatted(seams().size(), METHODS.size())), lines.toString());
		assertTrue(lines.contains("1\t%d\t(no mod)".formatted(always)), lines.toString());
		assertTrue(lines.contains("not translated: core.jar: it changes classes"), lines.toString());
	}

	private static Path mod(String name, String source) throws IOException {
		return Compiled.jar(folder.resolve(name + ".jar"), HookGame.against(Map.of("mod/" + name, source)));
	}

	@Test
	void saysInTheRankingThatAGeneratedHookCoversAPoint() throws Exception {
		Path out = folder.resolve("ranked.json");
		Files.writeString(folder.resolve("platform.json"), "{}");
		Main.main(new String[] {"seams", "--vanilla", vanilla.toString(), "--patched", patched.toString(), "--platform", platform.toString(),
				"--listing", listing("part", List.of("write()V")).toString(), "--config", folder.resolve("platform.json").toString(),
				"--out", out.toString()});

		Map<String, Object> points = new LinkedHashMap<>();
		for (Object seam : Json.asList(Json.parseObject(Files.readString(out)).get("seams"))) {
			for (Object point : Json.asList(((Map<?, ?>) seam).get("points"))) {
				points.put((String) ((Map<?, ?>) point).get("at"), ((Map<?, ?>) point).get("status"));
			}
		}
		assertEquals("generated", points.get(WORLD + "#write()V"), points.toString());
		assertEquals("open", points.get(WORLD + "#push()V"), points.toString());
	}

	@Test
	void writesWhatEachHookReliesOnWhereAsked() throws Exception {
		Path needs = folder.resolve("some/needs.json");
		build(listing, "needs", "--needs", needs.toString());
		String written = Files.readString(needs);
		Map<String, Object> read = Json.parseObject(written);

		assertEquals(List.of(List.of(WORLD + "#push()V")), read.get(WORLD + "#pop()V"), written);
		assertEquals(List.of(List.of(WORLD + "#extra()V")), read.get(WORLD + "#helper()V"), "added, but loaded only with its caller");
		assertEquals(Json.write(read, false), written);
	}

	@Test
	void refusesAListingThatDoesntFitTheGame() throws IOException {
		Path gone = Files.writeString(folder.resolve("gone.json"),
				"{\"classes\": [{\"class\": \"net/minecraft/World\", \"methods\": [{\"method\": \"gone()V\", \"kind\": \"changed\"}]}]}");
		IOException thrown = assertThrows(IOException.class, () -> Main.main(arguments(gone, "gone")));
		assertTrue(thrown.getMessage().contains("net/minecraft/World#gone()V"), thrown.getMessage());
	}

	@Test
	void refusesAListingItCantRead() throws IOException {
		Map<String, String> broken = new LinkedHashMap<>();
		broken.put("{", "broken");
		broken.put("{}", "no classes");
		broken.put("{\"classes\": [{}]}", "no name or no methods");
		broken.put("{\"classes\": [{\"class\": \"a\", \"methods\": [{}]}]}", "has no name");
		broken.put("{\"classes\": [{\"class\": \"a\", \"methods\": [{\"method\": \"b()V\", \"kind\": \"new\"}]}]}", "unknown kind: new");
		for (Map.Entry<String, String> one : broken.entrySet()) {
			Path file = Files.writeString(folder.resolve("broken.json"), one.getKey());
			IOException thrown = assertThrows(IOException.class, () -> Main.main(arguments(file, "broken")));
			assertTrue(thrown.getMessage().contains(one.getValue()), one.getKey() + ": " + thrown.getMessage());
		}
	}

	@Test
	void refusesABrokenConfig() throws IOException {
		Path broken = Files.writeString(folder.resolve("broken-config.json"), "{");
		Path mod = mod("measured", "package mod; public class measured {}");
		IOException thrown = assertThrows(IOException.class, () -> Main.main(arguments(listing, "config", "--mods", mod.toString(),
				"--report", folder.resolve("config.txt").toString(), "--config", broken.toString())));
		assertTrue(thrown.getMessage().contains("broken"), thrown.getMessage());
	}

	@Test
	void wantsAReportForTheModsItMeasures() {
		assertThrows(IllegalArgumentException.class, () -> Main.main(arguments(listing, "half", "--mods", "a.jar")));
	}
}
