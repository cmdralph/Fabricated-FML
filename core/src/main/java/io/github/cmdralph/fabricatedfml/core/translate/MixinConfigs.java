package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;
import io.github.cmdralph.fabricatedfml.core.resolve.Candidate;

/** Finds the mixin configs that Fabric Loader or Mixin would stop the game for, whatever is in them. */
public final class MixinConfigs {
	private MixinConfigs() {
	}

	/**
	 * The mods whose configs can't be used, with the reason.
	 *
	 * @param mods   in load order: of two with the same config name the first keeps it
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
			for (MixinConfig config : mod.file().mixins()) {
				String owner = owners.putIfAbsent(config.config(), mod.file().first().id());
				if (owner != null) unfit.putIfAbsent(mod.candidate(), "its mixin config " + config.config() + " has the same name as one of " + owner);
			}
		}
		return unfit;
	}
}
