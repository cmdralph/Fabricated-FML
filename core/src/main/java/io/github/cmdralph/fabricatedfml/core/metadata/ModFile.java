package io.github.cmdralph.fabricatedfml.core.metadata;

import java.util.List;

/**
 * What a {@code mods.toml}, with the manifest beside it where the platform reads it, says about its jar.
 *
 * @param loader             the language loader the mods ask for, {@code javafml} unless the file names another
 * @param mods               at least one
 * @param mixins             the mixin configs in order
 * @param accessTransformers paths inside the jar; the default one when the file lists none
 * @param clientSideOnly     whether a dedicated server leaves the jar out of the mods folder unloaded
 * @param refusal            why the jar's mods can't be used although the file reads, in words for the player; or null
 */
public record ModFile(String loader, String loaderVersion, String license, List<Mod> mods, List<MixinConfig> mixins,
		List<String> accessTransformers, boolean clientSideOnly, String refusal) {
	public ModFile {
		mods = List.copyOf(mods);
		mixins = List.copyOf(mixins);
		accessTransformers = List.copyOf(accessTransformers);
	}

	/** A file for both sides that nothing speaks against. */
	public ModFile(String loader, String loaderVersion, String license, List<Mod> mods, List<MixinConfig> mixins,
			List<String> accessTransformers) {
		this(loader, loaderVersion, license, mods, mixins, accessTransformers, false, null);
	}

	/** The mod whose id names the jar. */
	public Mod first() {
		return mods.get(0);
	}

	/** One {@code [[mods]]} entry. Texts are the mod's own, unescaped. */
	public record Mod(String id, String version, String name, String description, String authors, String url, String logo,
			String enumExtensions, List<Dependency> dependencies) {
		public Mod {
			dependencies = List.copyOf(dependencies);
		}
	}

	/**
	 * A {@code [[mixins]]} entry, or a config that Forge's manifest names; {@code behaviorVersion} is null when the mod leaves
	 * it to the platform.
	 */
	public record MixinConfig(String config, List<String> requiredMods, String behaviorVersion) {
		public MixinConfig {
			requiredMods = List.copyOf(requiredMods);
		}
	}

	/** A {@code [[dependencies.<mod>]]} entry. */
	public record Dependency(String id, Type type, String range, String reason, Ordering ordering, Side side) {
	}

	/** What a dependency's presence or absence means. */
	public enum Type {
		REQUIRED, OPTIONAL, INCOMPATIBLE, DISCOURAGED
	}

	/** Where the dependency loads relative to the mod naming it: {@code AFTER} means the mod loads after it. */
	public enum Ordering {
		BEFORE, AFTER, NONE
	}

	/** The side a dependency counts on. */
	public enum Side {
		CLIENT, SERVER, BOTH;

		public boolean includes(boolean client) {
			return this == BOTH || (this == CLIENT) == client;
		}
	}
}
