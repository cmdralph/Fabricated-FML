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
	 * where it asks nothing of the kind.
	 *
	 * @param manifest the main section of the jar's manifest, or null
	 */
	public String manifestProblem(Attributes manifest) {
		return this == FORGE && manifest != null ? ForgeManifest.problem(manifest) : null;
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
