package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.Versions;

/**
 * The platform whose mods this build runs, read from the file the build writes, so shared code names none.
 *
 * @param id           the platform's mod id
 * @param metadataPath where its mods keep their metadata
 * @param loaders      its language loaders' versions by name
 * @param mixinLevels  Mixin behaviour versions, ascending, and the Fabric Loader dependency that gives a mod each
 * @param defaultMixin the behaviour version of a config that names none
 * @param modMarkers   descriptors of the annotations whose classes the platform loads and constructs
 * @param hookMarkers  descriptors of the annotations whose classes it only loads
 * @param tweakable    the packages Fabric Loader applies class tweakers to, as internal name prefixes
 */
public record Platform(String id, String name, String version, String minecraft, String metadataPath, Map<String, String> loaders,
		Map<String, String> mixinLevels, String defaultMixin, List<String> modMarkers, List<String> hookMarkers, List<String> tweakable) {
	public Platform {
		loaders = Map.copyOf(loaders);
		mixinLevels = Map.copyOf(mixinLevels);
		modMarkers = List.copyOf(modMarkers);
		hookMarkers = List.copyOf(hookMarkers);
		tweakable = List.copyOf(tweakable);
	}

	public static Platform parse(String text) throws JsonException {
		Map<String, Object> json = Json.parseObject(text);
		return new Platform(string(json, "id"), string(json, "name"), string(json, "version"), string(json, "minecraft"), string(json, "metadata"),
				strings(json, "loaders"), strings(json, "mixinLevels"), string(json, "defaultMixin"), list(json, "modMarkers"),
				list(json, "hookMarkers"), list(json, "tweakable"));
	}

	public boolean isTweakable(String internalName) {
		for (String prefix : tweakable) {
			if (internalName.startsWith(prefix)) return true;
		}
		return false;
	}

	/**
	 * The Fabric Loader version a mod must depend on to get a Mixin behaviour version: that of the highest level not
	 * above it, or null when it is older than the platform accepts.
	 */
	public String loaderFor(String behaviour) {
		String best = null;
		for (String level : mixinLevels.keySet()) {
			if (Versions.compare(level, behaviour) <= 0 && (best == null || Versions.compare(level, best) > 0)) best = level;
		}
		return best == null ? null : mixinLevels.get(best);
	}

	private static String string(Map<String, Object> json, String key) throws JsonException {
		if (json.get(key) instanceof String value) return value;
		throw new JsonException("The platform file has no " + key);
	}

	private static Map<String, String> strings(Map<String, Object> json, String key) throws JsonException {
		if (!(json.get(key) instanceof Map<?, ?> values)) throw new JsonException("The platform file has no " + key);
		Map<String, String> result = new TreeMap<>();
		values.forEach((name, value) -> result.put(String.valueOf(name), String.valueOf(value)));
		return result;
	}

	private static List<String> list(Map<String, Object> json, String key) throws JsonException {
		if (!(json.get(key) instanceof List<?> values)) throw new JsonException("The platform file has no " + key);
		List<String> result = new ArrayList<>();
		for (Object value : values) result.add(String.valueOf(value));
		return result;
	}
}
