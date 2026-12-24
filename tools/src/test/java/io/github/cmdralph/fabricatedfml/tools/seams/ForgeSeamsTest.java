package io.github.cmdralph.fabricatedfml.tools.seams;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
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
 * The hook seams of a platform like Forge: a game that runs with other names than its mods use, and the ways Forge differs
 * from NeoForge. A game class's name here is the one that runs; {@code class_1} is Mojang's {@code World} to a mod.
 */
class ForgeSeamsTest {
	private static final String API = "net/minecraftforge/";
	private static final String PROVIDER = API + "common/capabilities/CapabilityProvider";
	private static final String STRUCTURE = "net/minecraft/world/level/levelgen/structure/Structure";
	private static final String WORLD = "net/minecraft/class_1";
	private static final String ASKER = "net/minecraft/class_2";
	private static final String RARITY = "net/minecraft/class_3";
	private static final String SCREEN = "net/minecraft/class_4";
	private static final String ATTRIBUTES = "file:data#forge:swim_speed|forge:nametag_distance|forge:entity_gravity"
			+ "|forge:block_reach|forge:entity_reach|forge:step_height_addition|forge:reach_distance|forge:attack_range";
	private static final List<String> EVENTS = List.of("Save", "Start", "Login", "Far", "Swim", "Helped", "Play", "Draw");

	@TempDir
	static Path folder;

	private static Path names;
	private static Path vanilla;
	private static Path patched;
	private static Path platform;
	private static Path listing;
	private static Path mod;
	private static Map<String, Object> result;
	private static List<String> report;

	private static Map<String, String> platform() {
		Map<String, String> sources = new LinkedHashMap<>();
		sources.put(API + "eventbus/api/Event", "package net.minecraftforge.eventbus.api; public abstract class Event {}");
		sources.put(API + "eventbus/api/IEventBus",
				"package net.minecraftforge.eventbus.api; public interface IEventBus { Event post(Event event); }");
		sources.put(API + "common/MinecraftForge",
				"package net.minecraftforge.common; public class MinecraftForge { public static net.minecraftforge.eventbus.api.IEventBus EVENT_BUS; }");
		for (String event : EVENTS) {
			sources.put(API + "event/" + event + "Event",
					"package net.minecraftforge.event; public class " + event + "Event extends net.minecraftforge.eventbus.api.Event {}");
		}
		// Forge's extension types have no name in common.
		sources.put(API + "common/extensions/IForgeBase",
				"package net.minecraftforge.common.extensions; public interface IForgeBase { default int base() { return 2; } }");
		sources.put(API + "common/extensions/IForgeWorld",
				"package net.minecraftforge.common.extensions; public interface IForgeWorld extends IForgeBase { default int speed() { return 1; } }");
		sources.put(PROVIDER, """
				package net.minecraftforge.common.capabilities;
				public class CapabilityProvider {
					protected void gatherCapabilities() {}
					public String getCapability() { return "x"; }
					public static void touch() {}
				}
				""");
		sources.put(API + "common/IExtensibleEnum", "package net.minecraftforge.common; public interface IExtensibleEnum {}");
		sources.put(API + "common/ForgeMod",
				"package net.minecraftforge.common; public class ForgeMod { public static final Object SWIM_SPEED = new Object(); }");
		sources.put(API + "fml/util/thread/SidedThreadGroup", "package net.minecraftforge.fml.util.thread; "
				+ "public class SidedThreadGroup extends ThreadGroup { public SidedThreadGroup() { super(\"x\"); } }");
		sources.put(API + "fml/util/thread/SidedThreadGroups", "package net.minecraftforge.fml.util.thread; "
				+ "public class SidedThreadGroups { public static final SidedThreadGroup SERVER = new SidedThreadGroup(); }");
		sources.put(API + "fml/config/ConfigTracker",
				"package net.minecraftforge.fml.config; public class ConfigTracker { public static void loadConfigs() {} }");
		sources.put(API + "server/ServerHooks", """
				package net.minecraftforge.server;
				public class ServerHooks {
					public static void login() { net.minecraftforge.fml.config.ConfigTracker.loadConfigs(); }
					public static void indirect() { login(); }
				}
				""");
		return sources;
	}

	private static String post(String event) {
		return "net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new net.minecraftforge.event." + event + "Event());";
	}

	/** A line starting with {@code +} is one the platform adds, one starting with {@code -} one it removes. */
	private static Map<String, String> game() {
		Map<String, String> sources = new LinkedHashMap<>();
		sources.put(WORLD, """
				package net.minecraft;
				-public class class_1 {
				+public class class_1 extends net.minecraftforge.common.capabilities.CapabilityProvider
				+		implements net.minecraftforge.common.extensions.IForgeWorld {
					private float friction;
					public float method_5() { return this.friction; }

					public float slide() {
				+		return method_5();
				-		return this.friction;
					}

					public void save() {
				+		gatherCapabilities();
				+		%s
					}

					public void helped() {
				+		net.minecraftforge.common.capabilities.CapabilityProvider.touch();
				+		%s
					}

					public int pace() {
				+		return speed();
				-		return 0;
					}

					public int floor() {
				+		return base();
				-		return 0;
					}

					public void start() {
				+		new Thread(net.minecraftforge.fml.util.thread.SidedThreadGroups.SERVER, "x");
				+		%s
					}

					public void login() {
				+		%s
				+		net.minecraftforge.server.ServerHooks.login();
					}

					public void far() {
				+		%s
				+		net.minecraftforge.server.ServerHooks.indirect();
					}

					public void swim() {
				+		Object attribute = net.minecraftforge.common.ForgeMod.SWIM_SPEED;
				+		%s
					}

					public String play(class_3 rarity) {
				+		%s
				+		return rarity.colour();
				-		return null;
					}
				}
				""".formatted(post("Save"), post("Helped"), post("Start"), post("Login"), post("Far"), post("Swim"), post("Play")));
		sources.put(ASKER, """
				package net.minecraft;
				public class class_2 {
					public String ask(class_1 world) {
				+		return world.getCapability();
				-		return null;
					}
				}
				""");
		sources.put(RARITY, """
				package net.minecraft;
				-public enum class_3 {
				-	COMMON;
				+public enum class_3 implements net.minecraftforge.common.IExtensibleEnum {
				+	COMMON("x");
				+	private final String colour;
				+	class_3(String colour) { this.colour = colour; }
				+	public String colour() { return this.colour; }
				+	public static class_3 create(String name) { return COMMON; }
				}
				""");
		sources.put(SCREEN, """
				package net.minecraft;
				public class class_4 {
					public void draw() {
				+		%s
					}
				}
				""".formatted(post("Draw")));
		sources.put(STRUCTURE, """
				package net.minecraft.world.level.levelgen.structure;
				public class Structure {
				+	private Object modified;
				+	public Object getModifiedStructureSettings() { return this.modified; }

					public Object settings() {
				+		return getModifiedStructureSettings();
				-		return null;
					}
				}
				""");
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

	/** A mod as Forge ships one: it calls classes by Mojang's names and members by SRG names. */
	private static Map<String, byte[]> mod() {
		Map<String, String> stubs = Map.of("net/minecraft/World", "package net.minecraft; public class World { public float m_5_() { return 0; } }",
				"net/minecraft/Rarity", "package net.minecraft; public class Rarity { public static Rarity create(String name) { return null; } }");
		Map<String, byte[]> files = new LinkedHashMap<>(Compiled.compile(Map.of("ice/Ice", """
				package ice;
				public class Ice extends net.minecraft.World {
					@Override public float m_5_() { return 1; }
					Object rarity() { return net.minecraft.Rarity.create("ice"); }
				}
				"""), Compiled.compile(stubs, Map.of())));
		files.put("META-INF/mods.toml", text("modLoader = \"javafml\"\nloaderVersion = \"[47,)\"\nlicense = \"x\"\n[[mods]]\nmodId = \"ice\"\n"));
		files.put("data/ice/attributes/reach.json", text("{\"attribute\": \"forge:block_reach\"}"));
		return files;
	}

	private static byte[] text(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	@BeforeAll
	static void run() throws Exception {
		names = Files.writeString(folder.resolve("names.txt"), String.join("\n", "names 1", "c net/minecraft/World " + WORLD,
				"c net/minecraft/Rarity " + RARITY, "m m_5_ method_5", "x " + SCREEN, ""));
		Map<String, String> sources = side('+');
		sources.putAll(platform());
		Map<String, byte[]> after = Compiled.compile(sources, Map.of());
		vanilla = Compiled.jar(folder.resolve("vanilla.jar"), Compiled.compile(side('-'), Map.of()));
		patched = Compiled.jar(folder.resolve("patched.jar"), only(after, "net/minecraft/"));
		platform = Compiled.jar(folder.resolve("platform.jar"), only(after, API));
		listing = listing(Map.of(WORLD, List.of("slide()F", "save()V", "helped()V", "pace()I", "floor()I", "start()V", "login()V", "far()V",
				"swim()V", "play(Lnet/minecraft/class_3;)Ljava/lang/String;"), ASKER, List.of("ask(Lnet/minecraft/class_1;)Ljava/lang/String;"),
				SCREEN, List.of("draw()V"), STRUCTURE, List.of("settings()Ljava/lang/Object;")));
		mod = Compiled.jar(folder.resolve("ice.jar"), mod());
		Path out = folder.resolve("hooks.json");
		Path written = folder.resolve("report.txt");
		Main.main(new String[] {"hookseams", "--kind", "forge", "--names", names.toString(), "--vanilla", vanilla.toString(), "--patched",
				patched.toString(), "--platform", platform.toString(), "--listing", listing.toString(), "--out", out.toString(), "--mods",
				mod.toString(), "--report", written.toString()});
		result = Json.parseObject(Files.readString(out));
		report = Files.readAllLines(written);
	}

	private static Path listing(Map<String, List<String>> methods) throws IOException {
		List<Object> classes = new ArrayList<>();
		methods.forEach((owner, listed) -> classes.add(Map.of("class", owner, "side", "common", "methods",
				listed.stream().map(method -> Map.of("method", method, "kind", "changed")).toList())));
		return Files.writeString(folder.resolve("listing.json"), Json.write(Map.of("classes", classes), false));
	}

	/** The methods loaded when the mods hit these triggers, by name, as the launch chooses them. */
	private static Set<String> loaded(String... hit) {
		List<String> triggers = Json.asList(result.get("triggers")).stream().map(String.class::cast).toList();
		Set<String> loaded = new TreeSet<>();
		for (Object one : Json.asList(result.get("seams"))) {
			Map<?, ?> seam = (Map<?, ?>) one;
			List<String> own = Json.asList(seam.get("triggers")).stream().map(place -> triggers.get(((Number) place).intValue())).toList();
			if (!own.isEmpty() && List.of(hit).stream().noneMatch(own::contains)) continue;
			((Map<?, ?>) seam.get("methods")).values().forEach(listed -> Json.asList(listed)
					.forEach(method -> loaded.add(((String) method).substring(0, ((String) method).indexOf('(')))));
		}
		return loaded;
	}

	private static boolean loadsFor(String trigger, String method) {
		assertFalse(loaded().contains(method), method + " is always there");
		return loaded(trigger).contains(method);
	}

	/** How many of the listed methods the mods of a report's line get. */
	private static int reached(String mods) {
		return report.stream().filter(line -> line.endsWith("\t" + mods)).map(line -> Integer.parseInt(line.split("\t")[1])).findFirst()
				.orElseThrow(() -> new AssertionError("No line for " + mods + ": " + report));
	}

	@Test
	void anInterfaceThatThePatchesPutOnAGameClassIsAnExtensionWhateverItsName() {
		assertTrue(loadsFor("speed()I", "pace"));
		assertTrue(loadsFor("base()I", "floor"), "and so is what it extends");
	}

	@Test
	void theSuperclassThatThePatchesGiveAGameClassIsAnExtensionToo() {
		assertTrue(loadsFor("getCapability()Ljava/lang/String;", "ask"));
	}

	@Test
	void alwaysLoadsWhatAGameClassDoesWithTheStateItsNewSuperclassKeeps() {
		assertTrue(loaded().contains("save"), loaded().toString());
		assertFalse(loaded().contains("helped"), "a helper of the superclass keeps nothing");
		assertFalse(loaded().contains("ask"), "another class asks for it as a mod does");
	}

	@Test
	void alwaysLoadsWhatStartsAThreadInAGroupThatTellsItsSide() {
		assertTrue(loaded().contains("start"), loaded().toString());
	}

	@Test
	void alwaysLoadsWhatACallAwayReadsTheSettingsOfAWorldButNotFartherAway() {
		assertTrue(loaded().contains("login"), loaded().toString());
		assertFalse(loaded().contains("far"), loaded().toString());
	}

	@Test
	void loadsWhatReadsAnAddedEnumsStateForModsThatAddConstantsByItsCreate() {
		assertTrue(loadsFor(RARITY + ".create", "play"));
	}

	@Test
	void knowsForgesAttributesAndTheGettersDataFilesChangeTheAnswersOf() {
		assertTrue(loadsFor(ATTRIBUTES, "swim"));
		assertTrue(loadsFor("file:data/forge/structure_modifier", "settings"));
	}

	@Test
	void findsTheGettersThePatchedGameAsksWhereVanillaReadsTheField() {
		assertTrue(loadsFor("method_5()F", "slide"));
	}

	/** The jar overrides and calls by Mojang's and SRG's names what runs under others. */
	@Test
	void readsAModUnderTheNamesTheGameRunsWith() {
		assertEquals(reached("(no mod)") + 3, reached("ice.jar"), report.toString());
	}

	@Test
	void reportsForgesSeamsAndTellsAClientClassByTheTable() throws Exception {
		Path config = Files.writeString(folder.resolve("platform.json"), "{\"clientPackages\": [], \"unsupported\": {}}");
		Path out = folder.resolve("seams.json");
		Path markdown = folder.resolve("seams.md");
		Main.main(new String[] {"seams", "--kind", "forge", "--names", names.toString(), "--vanilla", vanilla.toString(), "--patched",
				patched.toString(), "--platform", platform.toString(), "--config", config.toString(), "--mods", mod.toString(), "--out",
				out.toString(), "--markdown", markdown.toString()});
		Map<String, Object> sides = new LinkedHashMap<>();
		for (Object one : Json.asList(Json.parseObject(Files.readString(out)).get("seams"))) {
			Map<?, ?> seam = (Map<?, ?>) one;
			sides.put(String.valueOf(seam.get("id")), seam.get("side"));
		}
		assertEquals("client", sides.get("event:DrawEvent"), sides.toString());
		assertEquals("both", sides.get("event:SaveEvent"), sides.toString());
		assertTrue(Files.readString(markdown).contains("Forge's patched Minecraft calls into Forge"));
	}

	@Test
	void refusesAPlatformItDoesntKnow() {
		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
				() -> Main.main(new String[] {"seams", "--kind", "fabric"}));
		assertEquals("--kind is neoforge or forge, not fabric", refused.getMessage());
	}

	@Test
	void refusesForgeWithoutItsTableOfNames() {
		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
				() -> Main.main(new String[] {"seams", "--kind", "forge"}));
		assertTrue(refused.getMessage().contains("--names"), refused.getMessage());
	}
}
