package io.github.cmdralph.fabricatedfml.tools.seams;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.metadata.Dialect;
import io.github.cmdralph.fabricatedfml.core.names.Names;
import io.github.cmdralph.fabricatedfml.core.translate.FileTriggers;
import io.github.cmdralph.fabricatedfml.tools.Options;

/**
 * What the seam programs know of a platform by name or by habit. The platform's own classes have the names given here;
 * the game's are asked for by the names Mojang gives, and answered by those of the game that runs.
 *
 * @param product      what the platform is called
 * @param module       the folder of our build for it, and the package of our classes that are for it
 * @param platform     what the names of the platform's classes start with
 * @param api          what those of its API start with
 * @param beside       the packages below {@code api} that are no API of its features
 * @param bus          the event bus's package
 * @param modBusEvent  what marks an event of a mod's own bus
 * @param configSpec   the class of a configuration's specification
 * @param extensible   what marks an enum of the game's that mods add constants to
 * @param attributes   the fields of the platform's attributes, as {@code class.name}
 * @param everyMod     what a hook that serves every mod calls, as the starts of class names
 * @param depth        how many calls away from a hook such a call still counts
 * @param dataFiles    what mods ask for with data files, with every class by its whole name
 * @param habits       the ways the platform differs in that no name says
 * @param table        the table of names, where the game that runs has other names than Mojang's; else null
 */
record Vocabulary(String product, String module, String platform, String api, List<String> beside, String bus, String modBusEvent,
		String configSpec, String extensible, Set<String> attributes, List<String> everyMod, int depth, List<DataFiles> dataFiles,
		Set<Habit> habits, Names table) {
	/** A way of Forge's that NeoForge doesn't have. */
	enum Habit {
		/**
		 * No name tells an extension type: every interface and superclass that the patches give a game class is one, with all
		 * above it, and a method of one may be declared above it.
		 */
		UNNAMED_EXTENSIONS,
		/**
		 * Game objects carry state of the platform's in a superclass, which mods read through it without naming a hook: what a
		 * game class does with that itself is always needed.
		 */
		INHERITED_STATE,
		/** The platform tells the side of a thread by its group, so a hook that starts threads in one is always needed. */
		SIDED_THREADS,
		/** Mods add constants to an enum by calling its {@code create}, not with a file. */
		FACTORIES,
		/** The patched game already asks getters where vanilla's reads a field, which NeoForge only does at launch. */
		GETTERS_IN_PLACE
	}

	static final Vocabulary NEOFORGE = new Vocabulary("NeoForge", "neoforge", "net/neoforged/", "net/neoforged/neoforge/", List.of(),
			"net/neoforged/bus/", "net/neoforged/fml/event/IModBusEvent", "net/neoforged/neoforge/common/ModConfigSpec",
			"net/neoforged/fml/common/asm/enumextension/IExtensibleEnum",
			attributes("net/neoforged/neoforge/common/NeoForgeMod", "SWIM_SPEED", "NAMETAG_DISTANCE", "CREATIVE_FLIGHT", "GLIDING_FLIGHT"),
			List.of("net/neoforged/neoforge/network/registration/", "net/neoforged/neoforge/client/network/registration/"), 0,
			full(DataFiles.NEOFORGE, "net/neoforged/neoforge/", name -> name), Set.of(), null);

	/** The versions of the one game and platform of Forge's that is translated, which its metadata is read against. */
	private static final Dialect.Game FORGE_GAME = new Dialect.Game("1.20.1", "47.4.32", "17");

	/** @param table the names that the game runs with */
	static Vocabulary forge(Names table) {
		return new Vocabulary("Forge", "forge", "net/minecraftforge/", "net/minecraftforge/",
				List.of("eventbus/", "fml/", "forgespi/", "api/"), "net/minecraftforge/eventbus/", "net/minecraftforge/fml/event/IModBusEvent",
				"net/minecraftforge/common/ForgeConfigSpec", "net/minecraftforge/common/IExtensibleEnum",
				attributes("net/minecraftforge/common/ForgeMod", "SWIM_SPEED", "NAMETAG_DISTANCE", "ENTITY_GRAVITY", "BLOCK_REACH",
						"ENTITY_REACH", "STEP_HEIGHT_ADDITION"),
				// The loader reads and drops a world's settings where the server starts and stops, and every mod has some to read.
				List.of("net/minecraftforge/network/", "net/minecraftforge/fml/config/ConfigTracker"), 1,
				full(DataFiles.FORGE, "net/minecraftforge/", table::type), EnumSet.allOf(Habit.class), table);
	}

	/** By {@code --kind}, NeoForge's without one; Forge's needs {@code --names}. */
	static Vocabulary of(Options options) throws IOException {
		String kind = options.has("kind") ? options.path("kind").toString() : "neoforge";
		return switch (kind) {
			case "neoforge" -> NEOFORGE;
			case "forge" -> forge(Names.parse(Files.readString(options.path("names"), StandardCharsets.UTF_8)));
			default -> throw new IllegalArgumentException("--kind is neoforge or forge, not " + kind);
		};
	}

	private static List<DataFiles> full(List<DataFiles> files, String api, UnaryOperator<String> game) {
		return files.stream().map(one -> one.in(api, game)).toList();
	}

	private static Set<String> attributes(String owner, String... fields) {
		return Stream.of(fields).map(field -> owner + "." + field).collect(Collectors.toUnmodifiableSet());
	}

	boolean does(Habit habit) {
		return habits.contains(habit);
	}

	/** A class of the game by what the game that runs calls it. */
	String game(String mojang) {
		return table == null ? mojang : table.type(mojang);
	}

	/** Whether a class is one of the API's, by its name alone. */
	boolean inApi(String type) {
		return type.startsWith(api) && beside.stream().noneMatch(folder -> type.startsWith(folder, api.length()));
	}

	boolean isBus(String type) {
		return type.startsWith(bus);
	}

	/** What all events are. */
	String event() {
		return bus + "api/Event";
	}

	/** The type of the annotation that marks a listener. */
	String listener() {
		return "L" + bus + "api/SubscribeEvent;";
	}

	String tag() {
		return "L" + game("net/minecraft/tags/TagKey") + ";";
	}

	/** References to something else, which mods name for whatever they hold. */
	List<String> holders() {
		return List.of(game("net/minecraft/core/Holder"), "java/util/function/Supplier");
	}

	/** What the game shows the player and calls back itself. */
	List<String> shown() {
		return List.of(game("net/minecraft/client/gui/screens/Screen"), game("net/minecraft/client/gui/components/AbstractWidget"));
	}

	/** The getters that answer with what data files have changed, as {@code class.name}. */
	Map<String, DataFiles> modified() {
		Map<String, DataFiles> modified = new LinkedHashMap<>();
		String biome = game("net/minecraft/world/level/biome/Biome");
		for (String getter : List.of("getModifiedClimateSettings", "getModifiedSpecialEffects", "getModifiedEnvironmentAttributes")) {
			modified.put(biome + "." + getter, files("biome_modifier"));
		}
		modified.put(game("net/minecraft/world/level/levelgen/structure/Structure") + ".getModifiedStructureSettings",
				files("structure_modifier"));
		return modified;
	}

	/** The kind of data file of an id. */
	DataFiles files(String id) {
		return dataFiles.stream().filter(one -> one.id().equals(id)).findFirst()
				.orElseThrow(() -> new IllegalStateException(product + " has no data files " + id));
	}

	/** Finds in a jar what any of the data files is. */
	FileTriggers search() {
		return new FileTriggers(dataFiles.stream().map(one -> FileTriggers.PREFIX + one.trigger()).toList());
	}

	/** Whether a class of the game that runs is one only the client has. A nested class is where the one around it is. */
	boolean isClientClass(String type) {
		if (table == null) return false;
		int nested = type.indexOf('$');
		return table.clientClasses().contains(nested < 0 ? type : type.substring(0, nested));
	}

	Dialect dialect() {
		return table == null ? Dialect.NEOFORGE : Dialect.FORGE;
	}

	/** The versions that a jar's metadata is read against. */
	Dialect.Game versions() {
		return FORGE_GAME;
	}

	/** The mods' descriptions in a jar. */
	String modsFile() {
		return table == null ? "META-INF/neoforge.mods.toml" : "META-INF/mods.toml";
	}

	/** Our platform's description, from the root of the repository. */
	Path config() {
		return Path.of(module, "src", "main", "resources", "fabricated-fml", "platform.json");
	}
}
