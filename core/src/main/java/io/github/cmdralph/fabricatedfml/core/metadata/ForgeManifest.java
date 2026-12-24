package io.github.cmdralph.fabricatedfml.core.metadata;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;

/**
 * What a Forge jar's manifest registers with Mixin, as the default agent of Mixin 0.8.5 reads it, and the version it gives a
 * mod language. {@code MixinCompatibilityLevel} is not read: it only raises Mixin's own level, which Fabric Loader sets.
 */
final class ForgeManifest {
	private static final String CONFIGS = "MixinConfigs";
	private static final String CONNECTOR = "MixinConnector";
	private static final String TOKEN_PROVIDERS = "MixinTokenProviders";

	private ForgeManifest() {
	}

	/**
	 * The mixin configs that are applied: those named that end in {@code .json} and that the jar has. Mixin passes over any
	 * other name, and logs a config it can't find.
	 */
	static List<MixinConfig> configs(Attributes manifest, Predicate<String> holds) throws MetadataException {
		List<MixinConfig> configs = new ArrayList<>();
		for (String name : names(manifest)) {
			if (!name.endsWith(".json") || !holds.test(name)) continue;
			if (configs.size() == TomlEntries.MAX_LISTED) {
				throw new MetadataException("its manifest names more than " + TomlEntries.MAX_LISTED + " mixin configs");
			}
			configs.add(new MixinConfig(name, List.of(), null));
		}
		return configs;
	}

	/** What the manifest asks of Mixin that can't be done before the game starts, or that Mixin stops the game for. */
	static String problem(Attributes manifest) {
		String connector = manifest.getValue(CONNECTOR);
		if (connector != null) {
			return "it adds its mixins with its own code while the game starts (MixinConnector "
					+ ForgeModsTomlParser.shorten(connector.strip()) + "), which isn't supported";
		}
		if (manifest.getValue(TOKEN_PROVIDERS) != null) {
			return "it gives Mixin its own code to decide which mixins apply (MixinTokenProviders), which isn't supported";
		}
		return names(manifest).stream().filter(name -> !name.endsWith(".json") && name.contains(".json@")).findFirst()
				.map(name -> "its manifest names the mixin config " + ForgeModsTomlParser.shorten(name) + " with a phase, which Mixin refuses")
				.orElse(null);
	}

	/**
	 * A language provider's version as Forge finds it: that of the provider's package in the manifest, else the manifest's
	 * own, else the platform's major version. Ported from Forge's {@code LanguageLoadingProvider}.
	 *
	 * @param manifest the jar's whole manifest, or null
	 * @param provider the provider's binary class name
	 */
	static String languageVersion(Manifest manifest, String provider, String platformVersion) {
		String version = null;
		if (manifest != null) {
			Attributes section = manifest.getAttributes(provider.substring(0, provider.lastIndexOf('.') + 1).replace('.', '/'));
			if (section != null) version = section.getValue(Attributes.Name.IMPLEMENTATION_VERSION);
			if (version == null) version = manifest.getMainAttributes().getValue(Attributes.Name.IMPLEMENTATION_VERSION);
		}
		int dot = platformVersion.indexOf('.');
		return version != null ? version : dot < 0 ? platformVersion : platformVersion.substring(0, dot);
	}

	/** Each name once, in order. */
	private static Set<String> names(Attributes manifest) {
		Set<String> names = new LinkedHashSet<>();
		String listed = manifest.getValue(CONFIGS);
		if (listed != null) {
			for (String name : listed.split(",")) names.add(name.trim());
		}
		return names;
	}
}
