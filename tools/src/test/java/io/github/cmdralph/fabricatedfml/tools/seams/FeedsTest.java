package io.github.cmdralph.fabricatedfml.tools.seams;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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

/**
 * What has to be loaded for a hook to be of any use: the hooks that act on what it writes, and those whose state a mod fills
 * through a call, an enum constant, a file or a mixin. Each hook here posts an event of its own, so that all of them have a
 * trigger that says nothing of the others.
 */
class FeedsTest {
	private static final String RIG = "net/minecraft/Rig";
	private static final String TONE = "net/minecraft/Tone";
	private static final String API = "net/neoforged/neoforge/";
	private static final String EXTENSIBLE = "net/neoforged/fml/common/asm/enumextension/IExtensibleEnum";
	private static final String[] EVENTS = {"Stored", "Drawn", "Built", "Added", "Dumped", "Sloped", "Spawned", "Played", "Laid", "Sorted",
			"Flown", "Cached", "Ticked"};
	private static final List<String> METHODS = List.of("<init>()V", "store()V", "draw()Ljava/lang/String;", "add()V", "dump()I",
			"slope()Z", "spawn()Z", "play(Lnet/minecraft/Tone;)Ljava/lang/String;", "lay()V", "sort()V", "swim()V", "wade()V", "page()I",
			"fly()V", "cached()V", "tick()V");
	private static final String PRIORITIES = "file:data/recipe_priorities.json";
	private static final String ATTRIBUTES = "file:data#neoforge:swim_speed|neoforge:nametag_distance|neoforge:creative_flight"
			+ "|neoforge:gliding_flight";

	@TempDir
	static Path folder;

	private static Map<String, Object> result;
	private static List<String> report;

	private static Map<String, String> platform() {
		Map<String, String> sources = new LinkedHashMap<>();
		sources.put("net/neoforged/bus/api/Event", "package net.neoforged.bus.api; public abstract class Event {}");
		sources.put("net/neoforged/bus/api/IEventBus",
				"package net.neoforged.bus.api; public interface IEventBus { Event post(Event event); }");
		sources.put(EXTENSIBLE, "package net.neoforged.fml.common.asm.enumextension; public interface IExtensibleEnum {}");
		sources.put(API + "common/NeoForge",
				"package net.neoforged.neoforge.common; public class NeoForge { public static net.neoforged.bus.api.IEventBus EVENT_BUS; }");
		for (String event : EVENTS) {
			sources.put(API + "event/" + event + "Event",
					"package net.neoforged.neoforge.event; public class " + event + "Event extends net.neoforged.bus.api.Event {}");
		}
		sources.put(API + "event/AskEvent", """
				package net.neoforged.neoforge.event;
				public class AskEvent extends net.neoforged.bus.api.Event {
					public void deny(net.minecraft.Rig rig) { rig.setDenied(true); }
					public void look(net.minecraft.Rig rig) { rig.hashCode(); }
					void hide(net.minecraft.Rig rig) { rig.setDenied(true); }
				}
				""");
		sources.put(API + "client/Layouts", """
				package net.neoforged.neoforge.client;
				public class Layouts { public static void arrange() {} }
				""");
		sources.put(API + "common/crafting/RecipePriorityManager", """
				package net.neoforged.neoforge.common.crafting;
				public class RecipePriorityManager {
					private static final java.util.Map<String, Integer> PRIORITIES = new java.util.HashMap<>();
					void apply(String recipe) { PRIORITIES.put(recipe, 1); }
					public static Object priorities() { return PRIORITIES.get("x"); }
				}
				""");
		sources.put(API + "common/Keys", """
				package net.neoforged.neoforge.common;
				public class Keys {
					private static String held;
					public static String all() { return get(); }
					public static String get() {
						if (held == null) held = String.valueOf(1);
						return held;
					}
				}
				""");
		sources.put(API + "common/Tickets", """
				package net.neoforged.neoforge.common;
				public class Tickets {
					private static final Tickets HELD = new Tickets();
					private final java.util.Map<String, java.util.List<String>> near = new java.util.HashMap<>();
					private final java.util.Map<String, java.util.List<String>> far = new java.util.HashMap<>();
					private java.util.Map<String, java.util.List<String>> kept(boolean isFar) { return isFar ? far : near; }
					private void add(String chunk) { kept(true).computeIfAbsent(chunk, key -> new java.util.ArrayList<>()).add(chunk); }
					public static void force(String chunk) { HELD.add(chunk); }
					public static boolean isForced(String chunk) { return HELD.kept(false).containsKey(chunk); }
					public static int count() { return HELD.near.size() + HELD.far.size(); }
				}
				""");
		sources.put(API + "common/NeoForgeMod", """
				package net.neoforged.neoforge.common;
				public class NeoForgeMod {
					public static final Object SWIM_SPEED = new Object();
					public static Object loose = new Object();
				}
				""");
		return sources;
	}

	private static String post(String event) {
		return "net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event." + event + "Event());";
	}

	/** A line starting with {@code +} is one the platform adds, one starting with {@code -} one it removes. */
	private static Map<String, String> game() {
		Map<String, String> sources = new LinkedHashMap<>();
		sources.put(TONE, """
				package net.minecraft;
				-public enum Tone {
				-	LOW;
				+public enum Tone implements net.neoforged.fml.common.asm.enumextension.IExtensibleEnum {
				+	LOW("a");
				+	private final String sound;
				+	Tone(String sound) { this.sound = sound; }
				+	public String sound() { return this.sound; }
				}
				""");
		String rig = """
				package net.minecraft;
				public class Rig {
				+	public static final int MAX = Integer.parseInt("3");
				+	private String stored;
				+	private java.util.List<String> log;
				+	private boolean sloped;
				+	private boolean denied;

					public Rig() {
				+		%s
				+		this.log = new java.util.ArrayList<>();
				+		this.sloped = hashCode() > 0;
					}

					public void store() {
				+		%s
				+		this.stored = "x";
					}

					public String draw() {
				+		%s
				+		return this.stored;
				-		return null;
					}

					public void add() {
				+		%s
				+		this.log.add("x");
					}

					public int dump() {
				+		%s
				+		return this.log.size();
				-		return 0;
					}

					public boolean slope() {
				+		%s
				+		return this.sloped;
				-		return false;
					}
				+
				+	public void setDenied(boolean denied) { this.denied = denied; }

					public boolean spawn() {
				+		%s
				+		return this.denied;
				-		return false;
					}

					public String play(Tone tone) {
				+		%s
				+		return tone.sound();
				-		return null;
					}

					public void lay() {
				+		%s
				+		net.neoforged.neoforge.client.Layouts.arrange();
					}

					public void sort() {
				+		%s
				+		net.neoforged.neoforge.common.crafting.RecipePriorityManager.priorities();
					}

					public void swim() {
				+		Object speed = net.neoforged.neoforge.common.NeoForgeMod.SWIM_SPEED;
					}

					public void wade() {
				+		Object speed = net.neoforged.neoforge.common.NeoForgeMod.loose;
					}

					public int page() {
				+		return MAX;
				-		return 0;
					}

					public void fly() {
				+		%s
				+		Object speed = net.neoforged.neoforge.common.NeoForgeMod.SWIM_SPEED;
					}

					public void cached() {
				+		%s
				+		net.neoforged.neoforge.common.Keys.all();
					}

					public void tick() {
				+		%s
				+		net.neoforged.neoforge.common.Tickets.count();
					}
				}
				""";
		sources.put(RIG, rig.formatted(post("Built"), post("Stored"), post("Drawn"), post("Added"), post("Dumped"), post("Sloped"),
				post("Spawned"), post("Played"), post("Laid"), post("Sorted"), post("Flown"), post("Cached"), post("Ticked")));
		return sources;
	}

	private static Map<String, String> side(char kept) {
		Map<String, String> side = new LinkedHashMap<>();
		game().forEach((name, marked) -> {
			StringBuilder text = new StringBuilder();
			for (String line : marked.split("\n")) {
				if (!line.startsWith("+") && !line.startsWith("-")) text.append(line).append('\n');
				else if (line.charAt(0) == kept) text.append(line, 1, line.length()).append('\n');
			}
			side.put(name, text.toString());
		});
		return side;
	}

	private static Map<String, byte[]> only(Map<String, byte[]> classes, String prefix) {
		Map<String, byte[]> only = new LinkedHashMap<>();
		classes.forEach((path, bytes) -> {
			if (path.startsWith(prefix)) only.put(path, bytes);
		});
		return only;
	}

	@BeforeAll
	static void run() throws Exception {
		Map<String, String> sources = side('+');
		sources.putAll(platform());
		Map<String, byte[]> patchedAndPlatform = Compiled.compile(sources, Map.of());
		Path vanilla = Compiled.jar(folder.resolve("vanilla.jar"), Compiled.compile(side('-'), Map.of()));
		Path patched = Compiled.jar(folder.resolve("patched.jar"), only(patchedAndPlatform, "net/minecraft/"));
		Path platform = Compiled.jar(folder.resolve("platform.jar"), only(patchedAndPlatform, "net/neoforged/"));
		List<Map<String, Object>> methods = METHODS.stream().map(method -> Map.<String, Object>of("method", method, "kind", "changed")).toList();
		List<Map<String, Object>> classes = new ArrayList<>();
		classes.add(Map.of("class", RIG, "side", "common", "methods", methods));
		classes.add(Map.of("class", TONE, "side", "common", "methods", List.of(Map.of("method", "sound()Ljava/lang/String;", "kind", "added"))));
		Path listing = Files.writeString(folder.resolve("listing.json"), Json.write(Map.of("classes", classes), false));

		Path extending = Compiled.jar(folder.resolve("extends.jar"), Map.of(
				"META-INF/neoforge.mods.toml", text("modLoader = \"javafml\"\nloaderVersion = \"[1,)\"\nlicense = \"x\"\n"
						+ "[[mods]]\nmodId = \"extends\"\nversion = \"1\"\nenumExtensions = \"e.json\"\n"),
				"e.json", text("{\"entries\": [{\"enum\": \"" + TONE + "\", \"name\": \"EXTENDS_HIGH\", \"constructor\": "
						+ "\"(Ljava/lang/String;)V\", \"parameters\": [\"b\"]}]}")));
		Path mixes = Compiled.jar(folder.resolve("mixes.jar"), Compiled.compile(Map.of(
				"org/spongepowered/asm/mixin/Mixin", "package org.spongepowered.asm.mixin; public @interface Mixin { String[] targets(); }",
				"org/spongepowered/asm/mixin/injection/Inject",
				"package org.spongepowered.asm.mixin.injection; public @interface Inject { String[] method(); }",
				"mod/Mixes", """
						package mod;
						@org.spongepowered.asm.mixin.Mixin(targets = "net.neoforged.neoforge.client.Layouts")
						public class Mixes {
							@org.spongepowered.asm.mixin.injection.Inject(method = "arrange()V") private static void more() {}
						}
						"""), Map.of()));
		Path out = folder.resolve("hooks.json");
		Path written = folder.resolve("report.txt");
		Main.main(new String[] {"hookseams", "--vanilla", vanilla.toString(), "--patched", patched.toString(), "--platform",
				platform.toString(), "--listing", listing.toString(), "--out", out.toString(), "--mods", extending + "," + mixes, "--report",
				written.toString()});
		result = Json.parseObject(Files.readString(out));
		report = Files.readAllLines(written);
	}

	private static byte[] text(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static List<String> triggers() {
		return Json.asList(result.get("triggers")).stream().map(String.class::cast).toList();
	}

	private static List<String> triggersOf(Map<?, ?> seam) {
		return Json.asList(seam.get("triggers")).stream().map(place -> triggers().get(((Number) place).intValue())).toList();
	}

	private static Set<String> methodsOf(Map<?, ?> seam) {
		Set<String> methods = new TreeSet<>();
		((Map<?, ?>) seam.get("methods")).forEach((owner, listed) -> Json.asList(listed)
				.forEach(method -> methods.add(((String) method).substring(0, ((String) method).indexOf('(')))));
		return methods;
	}

	/** The methods loaded when the mods hit these triggers, as the launch chooses them. */
	private static Set<String> loaded(String... hit) {
		Set<String> loaded = new TreeSet<>();
		for (Object one : Json.asList(result.get("seams"))) {
			Map<?, ?> seam = (Map<?, ?>) one;
			if (triggersOf(seam).isEmpty() || List.of(hit).stream().anyMatch(triggersOf(seam)::contains)) loaded.addAll(methodsOf(seam));
		}
		return loaded;
	}

	private static String event(String name) {
		return API + "event/" + name + "Event";
	}

	@Test
	void loadsWhatActsOnWhatAHookStores() {
		assertTrue(loaded(event("Stored")).containsAll(List.of("store", "draw")), loaded(event("Stored")).toString());
	}

	/** An empty collection that a constructor puts in place says nothing; a value it works out does. */
	@Test
	void loadsNoReaderForABlankInitialValueButOneForAComputedOne() {
		Set<String> built = loaded(event("Built"));
		assertTrue(built.contains("slope"), built.toString());
		assertFalse(built.contains("dump"), built.toString());
		assertTrue(loaded(event("Added")).contains("dump"), loaded(event("Added")).toString());
	}

	@Test
	void loadsWhatReadsWhatAModFillsByACall() {
		for (String call : List.of(API + "event/AskEvent.deny", RIG + ".setDenied")) {
			assertTrue(loaded(call).contains("spawn"), call + ": " + loaded(call));
		}
		assertFalse(triggers().contains(API + "event/AskEvent.look"), "one that writes nothing");
		assertFalse(triggers().contains(API + "event/AskEvent.hide"), "one that no mod can call");
		assertFalse(triggers().contains(API + "common/Keys.all"), "a cache that serves only through the method that fills it");
	}

	/** What a method changes in a collection that another of the platform's hands it, it changes in the field. */
	@Test
	void loadsWhatReadsACollectionThatAModFillsThroughAGetter() {
		assertTrue(loaded(API + "common/Tickets.force").contains("tick"), triggers().toString());
		assertFalse(triggers().contains(API + "common/Tickets.isForced"), "one that only looks");
	}

	@Test
	void loadsWhatReadsWhatThePlatformAddedToAnEnumForAModThatExtendsIt() {
		assertTrue(loaded("enum:" + TONE).contains("play"), triggers().toString());
		assertFalse(loaded().contains("play"));
	}

	@Test
	void loadsWhatCallsAPlatformMethodForAMixinIntoIt() {
		for (String mixin : List.of("@" + API + "client/Layouts", "@" + API + "client/Layouts.arrange")) {
			assertTrue(loaded(mixin).contains("lay"), mixin + ": " + triggers());
		}
		assertFalse(loaded().contains("lay"));
	}

	@Test
	void loadsWhatReadsWhatAFileFillsForAModThatHasTheFile() {
		assertTrue(loaded(PRIORITIES).contains("sort"), triggers().toString());
	}

	/** Every pack is served with what the platform's own constants name: no mod has to name them. */
	@Test
	void alwaysLoadsWhatOnlyFixedValuesOfThePlatformsOwnTellOf() {
		assertTrue(loaded().containsAll(List.of("swim", "page")), loaded().toString());
		assertFalse(loaded().contains("wade"), "a field that can be changed: " + loaded());
	}

	/** An enchantment can give an entity an attribute of the platform's without any code. */
	@Test
	void loadsWhatReadsAnAttributeOfThePlatformsForDataThatNamesOne() {
		assertTrue(loaded(ATTRIBUTES).contains("fly"), triggers().toString());
		assertFalse(loaded().contains("fly"));
	}

	@Test
	void countsForAModTheConstantsItAddsAndItsMixinsIntoThePlatform() {
		int always = loaded().size();
		assertTrue(report.contains("%d\t%d\textends.jar".formatted(1 + 1, loaded("enum:" + TONE).size())), report.toString());
		assertTrue(report.stream().anyMatch(line -> line.endsWith("\tmixes.jar") && !line.startsWith("1\t" + always + "\t")),
				report.toString());
	}

	@Test
	void findsNoHookThatCanLoadWithoutOneThatReadsWhatItWrites() {
		int title = report.indexOf("hooks that can load without one that reads what they write:");
		assertTrue(title >= 0, report.toString());
		assertEquals("", report.get(title + 1), report.toString());
	}

	@Test
	void namesEachWriterThatCanLoadWithoutItsReader() {
		Listing.Method writer = new Listing.Method(RIG, "store()V", Listing.Kind.CHANGED, false);
		Listing.Method reader = new Listing.Method(RIG, "draw()Ljava/lang/String;", Listing.Kind.CHANGED, false);
		Map<Listing.Method, Set<Listing.Method>> readers = Map.of(writer, Set.of(reader));
		HookSeams.Seam writes = seam("a", "store()V");
		HookSeams.Seam both = seam("b", "store()V", "draw()Ljava/lang/String;");
		String expected = writer.at() + " without " + reader.at();

		assertEquals(List.of(), HookSeams.unread(readers, List.of(both)));
		assertEquals(List.of(expected), HookSeams.unread(readers, List.of(writes, both)), "a seam with the writer alone");
		assertEquals(List.of(expected), HookSeams.unread(readers, List.of(seam("always", "store()V"), both)), "the writer is always there");
		assertEquals(List.of(), HookSeams.unread(readers, List.of(seam("always", "draw()Ljava/lang/String;"), writes)));
	}

	private static HookSeams.Seam seam(String id, String... methods) {
		return new HookSeams.Seam(id, Set.of(), Map.of(RIG, Set.of(methods)));
	}
}
