package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;

import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;

/** Finds the mixin configs that Fabric Loader or Mixin would stop the game for, whatever is in them. */
public final class MixinConfigs {
	private MixinConfigs() {
	}

	/**
	 * A mod's configs that will be applied: not those that ask for a mod that isn't there, and of a name listed again the
	 * first. NeoForge does the same, and Fabric Loader stops at any name that comes twice.
	 */
	public static List<MixinConfig> applied(ModFile file, Set<String> loaded) {
		Set<String> names = new HashSet<>();
		return file.mixins().stream().filter(config -> loaded.containsAll(config.requiredMods()) && names.add(config.config())).toList();
	}

	/**
	 * The configs a library brings, which has no metadata but its manifest to say so. Mixin stops at one that isn't there,
	 * and takes no name that doesn't end in {@code .json}.
	 */
	public static List<MixinConfig> ofLibrary(SafeArchive library) {
		try {
			Attributes attributes = Discovery.manifest(library);
			String names = attributes == null ? null : attributes.getValue("MixinConfigs");
			if (names == null) return List.of();
			return Arrays.stream(names.split(",")).map(String::strip)
					.filter(name -> name.endsWith(".json") && library.isOnClassPath(name)).distinct()
					.map(name -> new MixinConfig(name, List.of(), null)).toList();
		} catch (IOException e) {
			return List.of(); // the check of the mod that brings it reads it too, and tells of it
		}
	}

	/** Those of a library's configs that are registered, if nothing else speaks against it: not the shadowed ones. */
	static List<MixinConfig> registered(Discovery.Library library, SafeArchive jar) {
		return listed(library, jar).stream().filter(config -> !library.shadowed().contains(config.config())).toList();
	}

	/** Those the platform has Mixin read. */
	static List<MixinConfig> listed(Discovery.Library library, SafeArchive jar) {
		return library.mixes() ? ofLibrary(jar) : List.of();
	}

	/**
	 * The mods whose configs can't be used, with the reason.
	 *
	 * @param loaded the ids of all mods that will be loaded
	 * @param taken  the config names that are used already, with whose they are
	 * @param ours   those of the platform's runtime and seams, needed or not
	 */
	public static Map<Candidate, String> unfit(List<ModJar> mods, Platform platform, Set<String> loaded, Map<String, String> taken, Collection<String> ours) {
		Map<Candidate, String> unfit = new LinkedHashMap<>();
		Map<String, String> owners = new HashMap<>(taken);
		for (String name : ours) owners.put(name, platform.name());
		for (ModJar mod : mods) {
			try {
				FabricMetadata.write(mod.file(), platform, null, loaded);
			} catch (MetadataException e) {
				unfit.putIfAbsent(mod.candidate(), e.getMessage());
			}
			for (MixinConfig config : applied(mod.file(), loaded)) {
				String owner = owners.get(config.config());
				if (owner != null) unfit.putIfAbsent(mod.candidate(), sameName(config, owner));
			}
		}
		return unfit;
	}

	/**
	 * Those of the mods with a config of the same name as another's, with the reason. For mods that can all be loaded
	 * otherwise: one that can't must not keep a name from the one it belongs to.
	 *
	 * @param mods   in load order: the first keeps the name
	 * @param loaded the ids of all mods that will be loaded
	 */
	static Map<Candidate, String> clashes(List<ModJar> mods, Set<String> loaded) {
		Map<Candidate, String> clashes = new LinkedHashMap<>();
		Map<String, Candidate> owners = new HashMap<>();
		for (ModJar mod : mods) {
			for (MixinConfig config : applied(mod.file(), loaded)) {
				Candidate owner = owners.putIfAbsent(config.config(), mod.candidate());
				if (owner != null) clashes.putIfAbsent(mod.candidate(), sameName(config, owner.file().first().id()));
			}
		}
		return clashes;
	}

	private static String sameName(MixinConfig config, String owner) {
		return "its mixin config " + config.config() + " has the same name as one of " + owner;
	}
}
