package io.github.cmdralph.fabricatedfml.core.translate;

import java.util.ArrayList;
import java.util.Collections;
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
 * @param namespace    the names the game has at runtime, as class tweakers call them
 * @param metadataPath where its mods keep their metadata
 * @param loaders      its language loaders' versions by name
 * @param mixinLevels  Mixin behaviour versions, ascending, and the Fabric Loader dependency that gives a mod each
 * @param defaultMixin the behaviour version of a config that names none
 * @param modMarkers   descriptors of the annotations whose classes the platform loads and constructs
 * @param hookMarkers  descriptors of the annotations whose classes it only loads
 * @param tweakable    the packages Fabric Loader applies class tweakers to, as internal name prefixes
 * @param clientPackages    internal name prefixes of classes a dedicated server doesn't have
 * @param suppliedLibraries the {@code group:artifact} of libraries that are there without a mod bundling them
 * @param unsupported       files whose presence in a jar means that it can't work, and why
 * @param languageService   the interface whose implementations, listed by a library, are mod languages
 * @param languageBase      the internal name of the platform's class for a language, whose {@code version()} is its
 *                          manifest's
 * @param versionLookup     the {@code owner.name(desc)} of the static method with which it looks that version up
 * @param redirects         calls of its module layers that a mod language makes, {@code owner.name(desc)} to the
 *                          {@code owner.name} of the static method that answers them on Fabric
 * @param typeChecks        its types that mods ask an object for and Fabric has another class for, each to the
 *                          {@code owner.name} of the static method that answers whether any object is what they mean
 */
public record Platform(String id, String name, String version, String minecraft, String namespace, String metadataPath, Map<String, String> loaders,
		Map<String, String> mixinLevels, String defaultMixin, List<String> modMarkers, List<String> hookMarkers, List<String> tweakable,
		List<String> clientPackages, List<String> suppliedLibraries, Map<String, String> unsupported, String languageService,
		String languageBase, String versionLookup, Map<String, String> redirects, Map<String, String> typeChecks) {
	public Platform {
		loaders = Map.copyOf(loaders);
		mixinLevels = Map.copyOf(mixinLevels);
		modMarkers = List.copyOf(modMarkers);
		hookMarkers = List.copyOf(hookMarkers);
		tweakable = List.copyOf(tweakable);
		clientPackages = List.copyOf(clientPackages);
		suppliedLibraries = List.copyOf(suppliedLibraries);
		// By name, so that of two the same one is the reason at every launch.
		unsupported = Collections.unmodifiableMap(new TreeMap<>(unsupported));
		redirects = Map.copyOf(redirects);
		typeChecks = Map.copyOf(typeChecks);
	}

	public static Platform parse(String text) throws JsonException {
		Map<String, Object> json = Json.parseObject(text);
		return new Platform(string(json, "id"), string(json, "name"), string(json, "version"), string(json, "minecraft"), string(json, "namespace"), string(json, "metadata"),
				strings(json, "loaders"), strings(json, "mixinLevels"), string(json, "defaultMixin"), list(json, "modMarkers"),
				list(json, "hookMarkers"), list(json, "tweakable"),
				list(json, "clientPackages"), list(json, "suppliedLibraries"), strings(json, "unsupported"), string(json, "languageService"),
				string(json, "languageBase"), string(json, "versionLookup"), strings(json, "redirects"), strings(json, "typeChecks"));
	}

	public boolean isTweakable(String internalName) {
		return startsWithAny(internalName, tweakable);
	}

	/** Whether a dedicated server lacks this class, so that naming it there says nothing about the mod. */
	public boolean isClientOnly(String internalName) {
		return startsWithAny(internalName, clientPackages);
	}

	private static boolean startsWithAny(String name, List<String> prefixes) {
		for (String prefix : prefixes) {
			if (name.startsWith(prefix)) return true;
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
