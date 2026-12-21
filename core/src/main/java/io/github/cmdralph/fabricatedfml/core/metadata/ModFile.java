package io.github.cmdralph.fabricatedfml.core.metadata;

import java.util.List;

/**
 * What a {@code mods.toml} says about its jar.
 *
 * @param loader             the language loader the mods ask for, {@code javafml} unless the file names another
 * @param mods               at least one
 * @param mixins             the mixin configs in order
 * @param accessTransformers paths inside the jar; the default one when the file lists none
 */
public record ModFile(String loader, String loaderVersion, String license, List<Mod> mods, List<MixinConfig> mixins,
		List<String> accessTransformers) {
	public ModFile {
		mods = List.copyOf(mods);
		mixins = List.copyOf(mixins);
		accessTransformers = List.copyOf(accessTransformers);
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

	/** A {@code [[mixins]]} entry; {@code behaviorVersion} is null when the mod leaves it to the platform. */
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
