package io.github.cmdralph.fabricatedfml.core.metadata;

import java.util.Set;
import java.util.function.Predicate;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

/** How a platform's jars describe themselves and their mods, in the metadata and the manifest. */
public enum Dialect {
	/** {@code neoforge.mods.toml}, which lists mixin configs and access transformers itself. */
	NEOFORGE(Set.of("MOD", "LIBRARY", "GAMELIBRARY"), Set.of("LIBRARY")),
	/** Forge 47's {@code mods.toml}, with mixin configs in the manifest. */
	FORGE(Set.of("MOD", "LIBRARY", "GAMELIBRARY", "LANGPROVIDER"), Set.of("LIBRARY", "LANGPROVIDER"));

	/**
	 * What the game is, which metadata can ask about.
	 *
	 * @param platform the platform's version
	 * @param java     the version of the Java that runs the game
	 */
	public record Game(String minecraft, String platform, String java) {
	}

	private final Set<String> jarTypes;
	private final Set<String> pluginTypes;

	Dialect(Set<String> jarTypes, Set<String> pluginTypes) {
		this.jarTypes = jarTypes;
		this.pluginTypes = pluginTypes;
	}

	/** What a jar can call itself in its manifest's {@code FMLModType}. */
	public Set<String> jarTypes() {
		return jarTypes;
	}

	/**
	 * Whether the platform puts a jar of this type among its launcher's plugins: it is no mod, and only there are mod
	 * languages looked for.
	 *
	 * @param type the manifest's {@code FMLModType}, or null
	 */
	public boolean isPluginType(String type) {
		return type != null && pluginTypes.contains(type);
	}

	/**
	 * Whether Mixin is told of the configs that the manifest of a jar of this type names. Forge's launcher shows it the jars
	 * beside the game, not its own plugins.
	 */
	public boolean mixesFrom(String type) {
		return this == NEOFORGE || !isPluginType(type);
	}

	/**
	 * The type the platform gives a jar: what its manifest says, or what the platform takes it for. Null for a jar in the
	 * mods folder that says nothing and describes no mods, which the platform passes over.
	 *
	 * @param named     the manifest's {@code FMLModType}, or null
	 * @param described whether the jar has the file that describes mods
	 * @param bundled   whether another jar bundles it
	 * @param around    the type of that jar, or null where it has none
	 */
	public String type(String named, boolean described, boolean bundled, String around) {
		if (named != null) return named;
		if (described) return "MOD";
		if (!bundled) return null;
		// Forge's locator for bundled jars passes a plugin's type on, and takes all others for libraries of the game.
		return this == NEOFORGE || around != null && isPluginType(around) ? "LIBRARY" : "GAMELIBRARY";
	}

	/**
	 * Whether the mods that a jar of this type describes are loaded. NeoForge takes a library that describes mods for one
	 * unless it is a mod language.
	 *
	 * @param brings whether it is a plugin that lists a mod language
	 */
	public boolean isMod(String type, boolean brings) {
		return type == null || !isPluginType(type) || this == NEOFORGE && !brings;
	}

	/** Whether the platform's list of mod files, which decides the load order, holds a jar of this type. */
	public boolean isListed(String type) {
		return "MOD".equals(type) || isListedLast(type);
	}

	/**
	 * Whether that list has a jar of this type after all the mods: Forge's {@code ModValidator} adds the libraries of the
	 * game after them.
	 */
	public boolean isListedLast(String type) {
		return this == FORGE && "GAMELIBRARY".equals(type);
	}

	/** Whether the platform's lists have the game and the platform after the mods folder, as Forge's locators do. */
	public boolean listsItselfLast() {
		return this == FORGE;
	}

	/**
	 * Whether the load order is one of jars, as Forge's {@code ModSorter} has it: a jar's mods stay together, and only the
	 * name of its first stands for it in another mod's dependency. NeoForge orders each mod by itself.
	 */
	public boolean sortsJars() {
		return this == FORGE;
	}

	/**
	 * The room that the guava of the platform gives the map of a {@code HashMultimap}, by whose order JarJar's selector goes
	 * through what it found: 32 places with the guava of Minecraft 1.20.1, 16 with that of 26.x.
	 */
	public int multimapCapacity() {
		return this == FORGE ? 17 : 16;
	}

	/** Whether a dedicated server does without the jars in the mods folder that say they are for the client only. */
	public boolean leavesOutClientOnly() {
		return this == FORGE;
	}

	/** Whether the platform's locator for bundled jars tells two that describe no mods apart by their files' names. */
	public boolean tellsLibrariesByFileName() {
		return this == FORGE;
	}

	/** Whether a mod language has a method for its version. Forge's has none; its jar's manifest gives it. */
	public boolean languagesSayTheirVersion() {
		return this == NEOFORGE;
	}

	/**
	 * What a jar's metadata and manifest say about it.
	 *
	 * @param manifest the main section of the jar's manifest, or null
	 * @param holds    whether the jar has a file of this name on its class path
	 */
	public ModFile parse(String text, Attributes manifest, Predicate<String> holds, Game game) throws MetadataException {
		Attributes attributes = manifest == null ? new Attributes() : manifest;
		return switch (this) {
			case NEOFORGE -> ModsTomlParser.parse(text, attributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION));
			case FORGE -> ForgeModsTomlParser.parse(text, attributes, holds, game);
		};
	}

	/**
	 * Why the platform's mods in a jar can't be used for what its manifest asks, whether or not the jar describes mods; null
	 * where it asks nothing of the kind. Forge stops at a type it doesn't know.
	 *
	 * @param manifest the main section of the jar's manifest, or null
	 */
	public String manifestProblem(Attributes manifest) {
		if (this != FORGE || manifest == null) return null;
		String type = manifest.getValue("FMLModType");
		if (type != null && !jarTypes.contains(type)) {
			return "its manifest gives it the FMLModType " + ForgeModsTomlParser.shorten(type) + ", which Forge doesn't know";
		}
		return ForgeManifest.problem(manifest);
	}

	/**
	 * The version of a mod language that a jar brings, as far as its manifest gives it; null where it gives none and the
	 * platform then takes the language for none.
	 *
	 * @param manifest the jar's whole manifest, or null
	 * @param provider the binary name of the class that is the language
	 */
	public String languageVersion(Manifest manifest, String provider, String platformVersion) {
		if (this == FORGE) return ForgeManifest.languageVersion(manifest, provider, platformVersion);
		return manifest == null ? null : manifest.getMainAttributes().getValue(Attributes.Name.IMPLEMENTATION_VERSION);
	}
}
