package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import io.github.cmdralph.fabricatedfml.core.archive.Hashing;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;

/** Writes the {@code fabric.mod.json} files a translated jar needs. */
public final class FabricMetadata {
	private FabricMetadata() {
	}

	/** A mod id as Fabric Loader accepts it: it allows no dot, and platform ids have no dash. */
	public static String fabricId(String id) {
		return id.replace('.', '-');
	}

	/**
	 * The jar's own metadata first, then one entry for each further Mixin behaviour version its configs ask for: Fabric
	 * Loader gives all configs of a mod the same one.
	 *
	 * @param tweaker the class tweaker's path, or null
	 * @param loaded  the ids of all mods that will be loaded; a config whose required mods aren't all there is left out
	 */
	public static List<String> write(ModFile file, Platform platform, String tweaker, Set<String> loaded) throws MetadataException {
		Map<String, List<String>> configs = new TreeMap<>();
		for (MixinConfig mixin : file.mixins()) {
			String behaviour = mixin.behaviorVersion() == null ? platform.defaultMixin() : mixin.behaviorVersion();
			String loader = platform.loaderFor(behaviour);
			if (loader == null) throw new MetadataException("its mixins ask for Mixin " + behaviour + ", which " + platform.name() + " no longer supports");
			if (loaded.containsAll(mixin.requiredMods())) configs.computeIfAbsent(loader, key -> new ArrayList<>()).add(mixin.config());
		}
		String usual = platform.loaderFor(platform.defaultMixin());
		Mod first = file.first();
		String id = fabricId(first.id());
		Map<String, Object> main = start(id, first.version(), usual, configs.remove(usual));
		main.put("name", first.name());
		main.put("description", first.description());
		if (!first.authors().isBlank()) main.put("authors", List.of(first.authors()));
		main.put("license", file.license());
		if (first.logo() != null && !first.logo().isBlank()) main.put("icon", first.logo());
		List<String> others = file.mods().stream().skip(1).map(mod -> fabricId(mod.id())).toList();
		if (!others.isEmpty()) main.put("provides", others);
		if (tweaker != null) main.put("accessWidener", tweaker);
		List<String> written = new ArrayList<>();
		written.add(Json.write(main, true));
		configs.forEach((loader, names) -> {
			Map<String, Object> more = start(mixinId(id, loader), first.version(), loader, names);
			more.put("name", first.name() + " (mixins)");
			written.add(Json.write(more, true));
		});
		return written;
	}

	/** At most the 64 characters Fabric Loader allows, and as unique as the id. */
	private static String mixinId(String id, String loader) {
		String suffix = "-mixins-" + loader.replace('.', '-');
		return (id.length() + suffix.length() <= 64 ? id : id.substring(0, 30) + "-" + Hashing.sha256(id).substring(0, 8)) + suffix;
	}

	private static Map<String, Object> start(String id, String version, String loader, List<String> mixins) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("schemaVersion", 1);
		json.put("id", id);
		json.put("version", version);
		json.put("environment", "*");
		json.put("depends", Map.of("fabricloader", ">=" + loader));
		if (mixins != null) json.put("mixins", mixins);
		return json;
	}
}
