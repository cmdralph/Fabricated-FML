package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small game with a method for each rule of the hook seams, before and after its patches, and its platform. In a game
 * source a line starting with {@code +} is one the platform adds, one starting with {@code -} one it removes. Each hook
 * posts an event of its own, named after it, so that a test can ask what a mod that hears it loads.
 */
final class HookGame {
	private static final String EVENTS = "net/neoforged/neoforge/event/";

	private HookGame() {
	}

	/** The events, each a plain subclass of the bus's. */
	private static final String[] PLAIN = {"Write", "Read", "Helper", "Push", "Pop", "CacheFill", "CacheUse", "MarkOne", "MarkTwo", "Enter",
			"Leave", "Set", "Record", "Lookup", "Count", "A", "B", "Tag", "Depth", "Capture", "Change", "Receive", "Menu", "Heard", "Marked",
			"Make", "MakeOther", "Use", "Climate"};

	private static String post(String event) {
		return "net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event." + event + "Event());";
	}

	private static Map<String, String> platform() {
		Map<String, String> sources = new LinkedHashMap<>();
		sources.put("net/neoforged/bus/api/Event", "package net.neoforged.bus.api; public abstract class Event {}");
		sources.put("net/neoforged/bus/api/IEventBus", "package net.neoforged.bus.api; public interface IEventBus {"
				+ " Event post(Event event); <T extends Event> void addListener(java.util.function.Consumer<T> listener); }");
		sources.put("net/neoforged/bus/api/SubscribeEvent", """
				package net.neoforged.bus.api;
				@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
				public @interface SubscribeEvent {}
				""");
		sources.put("net/neoforged/neoforge/common/Own", """
				package net.neoforged.neoforge.common;
				public class Own {
					public Own() { NeoForge.EVENT_BUS.addListener(this::onHeard); }
					private void onHeard(net.neoforged.neoforge.event.HeardEvent event) {}
					@net.neoforged.bus.api.SubscribeEvent
					static void onMarked(net.neoforged.neoforge.event.MarkedEvent event) {}
				}
				""");
		sources.put("net/neoforged/fml/event/IModBusEvent", "package net.neoforged.fml.event; public interface IModBusEvent {}");
		sources.put("net/neoforged/neoforge/common/NeoForge",
				"package net.neoforged.neoforge.common; public class NeoForge { public static net.neoforged.bus.api.IEventBus EVENT_BUS; }");
		for (String event : PLAIN) {
			sources.put(EVENTS + event + "Event",
					"package net.neoforged.neoforge.event; public class " + event + "Event extends net.neoforged.bus.api.Event {}");
		}
		sources.put(EVENTS + "DropsEvent", """
				package net.neoforged.neoforge.event;
				public class DropsEvent extends net.neoforged.bus.api.Event {
					public final float friction;
					public DropsEvent(net.minecraft.Block block, net.minecraft.World world) { friction = block.getFriction(world); }
				}
				""");
		sources.put(EVENTS + "WorldEvent", "package net.neoforged.neoforge.event; public class WorldEvent extends net.neoforged.bus.api.Event {}");
		sources.put(EVENTS + "LoadEvent", "package net.neoforged.neoforge.event; public class LoadEvent extends WorldEvent {}");
		sources.put(EVENTS + "ChunkLoadEvent", "package net.neoforged.neoforge.event; public class ChunkLoadEvent extends LoadEvent {}");
		sources.put(EVENTS + "RegisterThingsEvent", """
				package net.neoforged.neoforge.event;
				public class RegisterThingsEvent extends net.neoforged.bus.api.Event implements net.neoforged.fml.event.IModBusEvent {
					public void register(String thing) { net.neoforged.neoforge.common.Things.keep(thing); }
				}
				""");
		sources.put(EVENTS + "RegisterManagedEvent", """
				package net.neoforged.neoforge.event;
				public class RegisterManagedEvent extends net.neoforged.bus.api.Event implements net.neoforged.fml.event.IModBusEvent {}
				""");
		sources.put(EVENTS + "CommandsEvent", "package net.neoforged.neoforge.event; public class CommandsEvent extends net.neoforged.bus.api.Event {}");
		sources.put("net/neoforged/neoforge/common/StateSet", """
				package net.neoforged.neoforge.common;
				public class StateSet {
					private final java.util.Set<Object> states = new java.util.HashSet<>();
					public StateSet(Object first) { states.add(first); }
					public int size() { return states.size(); }
				}
				""");
		sources.put("net/neoforged/neoforge/common/Unasked", """
				package net.neoforged.neoforge.common;
				public class Unasked {
					private final java.util.Set<Object> states = new java.util.HashSet<>();
					public Unasked(Object first) { states.add(first); }
					public boolean equals(Object other) { return other instanceof Unasked unasked && unasked.states.equals(states); }
				}
				""");
		sources.put("net/neoforged/neoforge/common/Extender", """
				package net.neoforged.neoforge.common;
				public class Extender {
					public static void extend(Object states) {
						if (!(states instanceof StateSet)) throw new IllegalStateException();
					}
				}
				""");
		sources.put("net/neoforged/neoforge/common/Things", """
				package net.neoforged.neoforge.common;
				public class Things {
					private static final java.util.Map<String, String> THINGS = new java.util.HashMap<>();
					static void unused() {}
					public static void keep(String thing) { THINGS.put(thing, thing); }
					public static String find(String name) { return THINGS.get(name); }
				}
				""");
		for (String event : List.of("Tabs", "Layers")) {
			sources.put(EVENTS + "Register" + event + "Event", """
					package net.neoforged.neoforge.event;
					public class Register%sEvent extends net.neoforged.bus.api.Event implements net.neoforged.fml.event.IModBusEvent {}
					""".formatted(event));
		}
		sources.put("net/neoforged/neoforge/common/Posting", """
				package net.neoforged.neoforge.common;
				public class Posting {
					public static void tabs() { NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.RegisterTabsEvent()); }
					public static void other() { NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.WriteEvent()); }
					public static String plain() { return "x"; }
				}
				""");
		sources.put("net/neoforged/neoforge/common/Layers", """
				package net.neoforged.neoforge.common;
				public class Layers {
					private static final java.util.List<String> LAYERS = new java.util.ArrayList<>();
					public static void init() { NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.RegisterLayersEvent()); }
					public static void draw() { NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.WriteEvent()); }
					public static int size() { return LAYERS.size(); }
				}
				""");
		sources.put("net/neoforged/neoforge/common/Manager", """
				package net.neoforged.neoforge.common;
				public class Manager {
					public static void init() { NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.RegisterManagedEvent()); }
					public static String find() { return "x"; }
				}
				""");
		sources.put("net/neoforged/neoforge/common/Commands", """
				package net.neoforged.neoforge.common;
				public class Commands {
					private static Object dispatcher;
					public static void init() {
						dispatcher = new Object();
						NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.CommandsEvent());
					}
					public static Object run() { return dispatcher; }
				}
				""");
		sources.put("net/neoforged/neoforge/common/State", """
				package net.neoforged.neoforge.common;
				public class State {
					private static final java.util.ArrayDeque<String> STACK = new java.util.ArrayDeque<>();
					private static final java.util.Map<String, String> TABLE = new java.util.HashMap<>();
					private static final Object MARK = new Object();
					private static String cached;
					private static String held;
					private static int depth;
					public static void push() { STACK.push("x"); }
					public static void pop() { STACK.pop(); }
					public static String cache() {
						if (cached == null) cached = "x";
						return cached;
					}
					public static Object mark() { return MARK; }
					public static void enter() { depth++; }
					public static void leave() { depth--; }
					public static void set(String value) { held = value; }
					public static String current() { return held; }
					public static void record(String key) {
						java.util.Map<String, String> table = TABLE;
						table.put(key, key);
					}
					public static String lookup(String key) { return TABLE.get(key); }
					public static int count(String key) {
						java.util.List<String> own = new java.util.ArrayList<>();
						own.add(TABLE.get(key));
						return own.size();
					}
				}
				""");
		sources.put("net/neoforged/neoforge/common/ModConfigSpec", """
				package net.neoforged.neoforge.common;
				public class ModConfigSpec {
					public static class Value implements java.util.function.Supplier<Boolean> { public Boolean get() { return true; } }
				}
				""");
		sources.put("net/neoforged/neoforge/common/Config", """
				package net.neoforged.neoforge.common;
				public class Config {
					public static final ModConfigSpec SPEC = new ModConfigSpec();
					public static final ModConfigSpec.Value FIX = new ModConfigSpec.Value();
					public static boolean fix() { return FIX.get(); }
				}
				""");
		sources.put("net/neoforged/neoforge/common/Tags", """
				package net.neoforged.neoforge.common;
				public class Tags {
					public static final net.minecraft.tags.TagKey<String> ORES = new net.minecraft.tags.TagKey<>();
				}
				""");
		sources.put("net/neoforged/neoforge/network/registration/Channels", """
				package net.neoforged.neoforge.network.registration;
				public class Channels {
					public static void receive() { Own.TICKER.hashCode(); new Own(); new Errand(); }
				}
				""");
		sources.put("net/neoforged/neoforge/network/registration/Errand", """
				package net.neoforged.neoforge.network.registration;
				class Errand implements net.neoforged.neoforge.common.Queued.Named { public void handle() {} }
				""");
		sources.put("net/neoforged/neoforge/network/registration/Own", """
				package net.neoforged.neoforge.network.registration;
				class Own implements net.neoforged.neoforge.common.Guard {
					static final net.neoforged.neoforge.common.Ticker TICKER = world -> {};
					static final net.neoforged.neoforge.common.Chore CHORE = () -> {};
					public void guard(net.minecraft.World world) {}
				}
				""");
		for (String one : List.of("Ticker.tick", "Guard.guard", "Sleeper.sleep")) {
			String[] type = one.split("\\.");
			sources.put("net/neoforged/neoforge/common/" + type[0], "package net.neoforged.neoforge.common; public interface " + type[0]
					+ " { void " + type[1] + "(net.minecraft.World world); }");
		}
		sources.put("net/neoforged/neoforge/common/Queued",
				"package net.neoforged.neoforge.common; public interface Queued { void handle(); interface Named extends Queued {} }");
		sources.put("net/neoforged/neoforge/common/Chore", "package net.neoforged.neoforge.common; public interface Chore { void work(); }");
		sources.put("net/neoforged/neoforge/common/Napper", "package net.neoforged.neoforge.common; public interface Napper { void nap(); }");
		sources.put("net/neoforged/neoforge/common/Dozer", """
				package net.neoforged.neoforge.common;
				public interface Dozer { static Sleeper sleeper() { return world -> {}; } }
				""");
		sources.put("net/neoforged/neoforge/common/conditions/ICondition", """
				package net.neoforged.neoforge.common.conditions;
				public interface ICondition { static void read() {} }
				""");
		sources.put("net/neoforged/neoforge/client/ModsButton", """
				package net.neoforged.neoforge.client;
				public class ModsButton extends net.minecraft.client.gui.components.AbstractWidget {}
				""");
		sources.put("net/neoforged/neoforge/common/extensions/IBlockExtension", """
				package net.neoforged.neoforge.common.extensions;
				public interface IBlockExtension {
					default float getFriction(net.minecraft.World world) { return 1; }
				}
				""");
		sources.put("net/neoforged/neoforge/common/Shearable", """
				package net.neoforged.neoforge.common;
				public interface Shearable {
					void shear(net.minecraft.World world);
					int size();
				}
				""");
		sources.put("net/neoforged/neoforge/common/FakeBlock", """
				package net.neoforged.neoforge.common;
				public class FakeBlock extends net.minecraft.Block {
					@Override
					public float getFriction(net.minecraft.World world) { return 0; }
				}
				""");
		sources.put("net/neoforged/neoforge/common/FakeBlockFactory", """
				package net.neoforged.neoforge.common;
				public class FakeBlockFactory {
					public static net.minecraft.Block get() { return new FakeBlock(); }
				}
				""");
		sources.put("net/neoforged/neoforge/common/Extra", "package net.neoforged.neoforge.common; public interface Extra {}");
		sources.put("net/neoforged/neoforge/common/loot/LootModifierManager", """
				package net.neoforged.neoforge.common.loot;
				public class LootModifierManager {
					public static Object all() { return null; }
				}
				""");
		sources.put("net/neoforged/neoforge/common/Hooks", """
				package net.neoforged.neoforge.common;
				public class Hooks {
					public static boolean spawn(Object entity) { return entity instanceof Extra; }
					public static float first(net.minecraft.Block block, net.minecraft.World world) { return second(block, world); }
					private static float second(net.minecraft.Block block, net.minecraft.World world) { return third(block, world); }
					private static float third(net.minecraft.Block block, net.minecraft.World world) { return block.getFriction(world); }
					public static Object loot() { return net.neoforged.neoforge.common.loot.LootModifierManager.all(); }
				}
				""");
		return sources;
	}

	private static Map<String, String> game() {
		Map<String, String> sources = new LinkedHashMap<>();
		sources.put("net/minecraft/tags/TagKey", "package net.minecraft.tags; public class TagKey<T> {}");
		sources.put("net/minecraft/client/gui/components/AbstractWidget",
				"package net.minecraft.client.gui.components; public class AbstractWidget {}");
		sources.put("net/minecraft/Block", """
				package net.minecraft;
				-public class Block {
				+public class Block implements net.neoforged.neoforge.common.extensions.IBlockExtension {
				}
				""");
		sources.put("net/minecraft/Slime", """
				package net.minecraft;
				public class Slime extends Block {
				+	@Override
				+	public float getFriction(World world) { return 2; }
				}
				""");
		sources.put("net/minecraft/world/level/biome/Biome", """
				package net.minecraft.world.level.biome;
				public final class Biome {
				+	public String getModifiedClimateSettings() { return "x"; }
				}
				""");
		sources.put("net/minecraft/server/packs/repository/Pack", """
				package net.minecraft.server.packs.repository;
				public class Pack {
					public static int readPackMetadata() {
				+		return 2;
				-		return 1;
					}
				}
				""");
		sources.put("net/minecraft/World", """
				package net.minecraft;
				public class World {
				+	private String note;
				+	public int depth;
				+	private boolean capturing;
				+	private String made;
				+	private java.util.function.Supplier<Object> given;
					private Object kept;

					public World() {}

					public World(Object kept) { this.kept = kept; }
				+
				+	public World(java.util.function.Supplier<Object> given) { this(given, "x"); }
				+
				+	World(java.util.function.Supplier<Object> given, String note) { this.given = given; }

					public Object kept() {
				+		return this.given == null ? this.kept : this.given.get();
				-		return this.kept;
					}

					public void make() {
				+		%s
				+		fillMade();
					}

					public void makeOther() {
				+		%s
				+		fillMade();
					}
				+
				+	private void fillMade() {
				+		this.made = "x";
				+	}

					public void use() {
				+		%s
				+		Object got = this.made;
					}

					public void write() {
				+		%s
				+		this.note = "x";
					}

					public String read() {
				+		%s
				+		return this.note;
				-		return null;
					}

					public int follow() {
				+		return this.note == null ? 0 : 1;
				-		return 0;
					}

					public int plain() {
				+		return 2;
				-		return 1;
					}

					public void helper() {
				+		%s
				+		extra();
					}
				+
				+	private void extra() {}
				+
				+	public void open() {}

					public void push() {
				+		%s
				+		net.neoforged.neoforge.common.State.push();
					}

					public void pop() {
				+		%s
				+		net.neoforged.neoforge.common.State.pop();
					}

					public void cacheFill() {
				+		%s
				+		net.neoforged.neoforge.common.State.cache();
					}

					public void cacheUse() {
				+		%s
				+		net.neoforged.neoforge.common.State.cache();
					}

					public void markOne() {
				+		%s
				+		net.neoforged.neoforge.common.State.mark();
					}

					public void markTwo() {
				+		%s
				+		net.neoforged.neoforge.common.State.mark();
					}

					public void enter() {
				+		%s
				+		net.neoforged.neoforge.common.State.enter();
					}

					public void leave() {
				+		%s
				+		net.neoforged.neoforge.common.State.leave();
					}

					public void set() {
				+		%s
				+		net.neoforged.neoforge.common.State.set("x");
					}

					public void record() {
				+		%s
				+		net.neoforged.neoforge.common.State.record("x");
					}

					public void lookup() {
				+		%s
				+		net.neoforged.neoforge.common.State.lookup("x");
					}

					public void count() {
				+		%s
				+		net.neoforged.neoforge.common.State.count("x");
					}

					public void both() {
				+		%s
				+		%s
					}

					public void onlyA() {
				+		%s
					}

					public void deepen() {
				+		%s
				+		this.depth = 1;
					}

					public void load() {
				+		net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.LoadEvent());
					}

					public void heard() {
				+		%s
					}
					public void marked() {
				+		%s
					}
					public void tagged() {
				+		%s
				+		Object tag = net.neoforged.neoforge.common.Tags.ORES;
					}

					public void configured() {
				+		net.neoforged.neoforge.common.Config.fix();
					}

					public void receive() {
				+		%s
				+		net.neoforged.neoforge.network.registration.Channels.receive();
					}

					public Object states() {
				-		return new Object();
				+		return new net.neoforged.neoforge.common.StateSet("");
					}

					public Object unasked() {
				-		return new Object();
				+		return new net.neoforged.neoforge.common.Unasked("");
					}

					public void tickOwn(Object ticker) {
				+		((net.neoforged.neoforge.common.Ticker) ticker).tick(this);
					}

					public void guardOwn(Object guard) {
				+		((net.neoforged.neoforge.common.Guard) guard).guard(this);
					}

					public void handleOwn(Object queued) {
				+		((net.neoforged.neoforge.common.Queued) queued).handle();
					}

					public void workOwn(Object chore) {
				+		((net.neoforged.neoforge.common.Chore) chore).work();
					}

					public void napOther(Object napper) {
				+		((net.neoforged.neoforge.common.Napper) napper).nap();
					}

					public void sleepOther(Object sleeper) {
				+		((net.neoforged.neoforge.common.Sleeper) sleeper).sleep(this);
					}

					public void doze(Object target) {
				+		if (target instanceof net.neoforged.neoforge.common.Dozer) net.neoforged.neoforge.common.Dozer.sleeper();
					}

					public void conditional() {
				+		net.neoforged.neoforge.common.conditions.ICondition.read();
					}

					public void menu() {
				+		%s
				+		new net.neoforged.neoforge.client.ModsButton();
					}

					public void drop(Block block) {
				+		net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.DropsEvent(block, this));
					}

					public void slide(Block block) {
				+		block.getFriction(this);
					}

					public void slideFar(Block block) {
				+		net.neoforged.neoforge.common.Hooks.first(block, this);
					}

					public void shear(Object target) {
				+		if (target instanceof net.neoforged.neoforge.common.Shearable shearable) {
				+			shearable.shear(this);
				+			shearable.size();
				+		}
					}

					public void spawn(Object entity) {
				+		net.neoforged.neoforge.common.Hooks.spawn(entity);
					}

					public void capture() {
				+		%s
				+		this.capturing = true;
				+		change();
				+		this.capturing = false;
					}

					public void change() {
				+		%s
				+		if (this.capturing) return;
					}

					public void thing() {
				+		net.neoforged.neoforge.common.Things.find("x");
					}

					public void managed() {
				+		net.neoforged.neoforge.common.Manager.find();
					}

					public void command() {
				+		net.neoforged.neoforge.common.Commands.run();
					}

					public void loot() {
				+		net.neoforged.neoforge.common.Hooks.loot();
					}

					public void dispatch() {
				+		net.neoforged.neoforge.common.Posting.plain();
					}

					public void layers() {
				+		net.neoforged.neoforge.common.Layers.size();
					}

					public void climate(net.minecraft.world.level.biome.Biome biome) {
				+		biome.getModifiedClimateSettings();
					}

					public void climateTold(net.minecraft.world.level.biome.Biome biome) {
				+		%s
				+		biome.getModifiedClimateSettings();
					}

					public void climateAndMore(net.minecraft.world.level.biome.Biome biome) {
				+		biome.getModifiedClimateSettings();
				+		net.neoforged.neoforge.common.State.mark();
					}
				}
				""".formatted(post("Make"), post("MakeOther"), post("Use"), post("Write"), post("Read"), post("Helper"), post("Push"), post("Pop"), post("CacheFill"), post("CacheUse"),
				post("MarkOne"), post("MarkTwo"), post("Enter"), post("Leave"), post("Set"), post("Record"), post("Lookup"), post("Count"),
				post("A"), post("B"), post("A"), post("Depth"), post("Heard"), post("Marked"), post("Tag"), post("Receive"), post("Menu"), post("Capture"),
				post("Change"), post("Climate")));
		return sources;
	}

	/** One side of the game's sources. */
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

	static Map<String, byte[]> vanillaJar() {
		return Compiled.compile(side('-'), Map.of());
	}

	static Map<String, byte[]> patchedJar() {
		return only(patchedAndPlatform(), "net/minecraft/");
	}

	static Map<String, byte[]> platformJar() {
		return only(patchedAndPlatform(), "net/neoforged/");
	}

	/** The classes of mods, compiled against the patched game and the platform. */
	static Map<String, byte[]> against(Map<String, String> sources) {
		return Compiled.compile(sources, patchedAndPlatform());
	}

	private static Map<String, byte[]> patchedAndPlatform() {
		Map<String, String> sources = side('+');
		sources.putAll(platform());
		return Compiled.compile(sources, Map.of());
	}

	private static Map<String, byte[]> only(Map<String, byte[]> classes, String prefix) {
		Map<String, byte[]> only = new LinkedHashMap<>();
		classes.forEach((path, bytes) -> {
			if (path.startsWith(prefix)) only.put(path, bytes);
		});
		return only;
	}
}
