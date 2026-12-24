package io.github.cmdralph.fabricatedfml.core.translate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

import io.github.cmdralph.fabricatedfml.core.archive.ArchiveException;
import io.github.cmdralph.fabricatedfml.core.archive.SafeArchive;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.Dialect;
import io.github.cmdralph.fabricatedfml.core.metadata.MetadataException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile;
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
 * @param dialect           how its jars describe themselves; {@code dialect} in the file, {@code neoforge} where it has none
 * @param versionOverrides  versions that a range is also tried with, because the platform counts what was made for them as
 *                          made for its own, by {@code mod.<id>} or {@code languageloader.<name>}
 */
public record Platform(String id, String name, String version, String minecraft, String namespace, String metadataPath, Map<String, String> loaders,
		Map<String, String> mixinLevels, String defaultMixin, List<String> modMarkers, List<String> hookMarkers, List<String> tweakable,
		List<String> clientPackages, List<String> suppliedLibraries, Map<String, String> unsupported, String languageService,
		String languageBase, String versionLookup, Map<String, String> redirects, Map<String, String> typeChecks, Dialect dialect,
		Map<String, List<String>> versionOverrides) {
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
		versionOverrides = Map.copyOf(versionOverrides);
	}

	/** A platform of NeoForge's dialect, which takes every range by itself. */
	public Platform(String id, String name, String version, String minecraft, String namespace, String metadataPath,
			Map<String, String> loaders, Map<String, String> mixinLevels, String defaultMixin, List<String> modMarkers,
			List<String> hookMarkers, List<String> tweakable, List<String> clientPackages, List<String> suppliedLibraries,
			Map<String, String> unsupported, String languageService, String languageBase, String versionLookup,
			Map<String, String> redirects, Map<String, String> typeChecks) {
		this(id, name, version, minecraft, namespace, metadataPath, loaders, mixinLevels, defaultMixin, modMarkers, hookMarkers, tweakable,
				clientPackages, suppliedLibraries, unsupported, languageService, languageBase, versionLookup, redirects, typeChecks,
				Dialect.NEOFORGE, Map.of());
	}

	public static Platform parse(String text) throws JsonException {
		Map<String, Object> json = Json.parseObject(text);
		return new Platform(string(json, "id"), string(json, "name"), string(json, "version"), string(json, "minecraft"), string(json, "namespace"), string(json, "metadata"),
				strings(json, "loaders"), strings(json, "mixinLevels"), string(json, "defaultMixin"), list(json, "modMarkers"),
				list(json, "hookMarkers"), list(json, "tweakable"),
				list(json, "clientPackages"), list(json, "suppliedLibraries"), strings(json, "unsupported"), string(json, "languageService"),
				string(json, "languageBase"), string(json, "versionLookup"), strings(json, "redirects"), strings(json, "typeChecks"),
				dialect(json), overrides(json));
	}

	/**
	 * The main section of a jar's manifest, for {@link #parseMetadata}, or null. One that can't be read says nothing to
	 * NeoForge's dialect. Forge refuses such a jar, and without what it says its mixins would be missing without a word.
	 */
	Attributes mainSection(SafeArchive archive) throws IOException {
		Attributes attributes = Discovery.manifest(archive);
		if (attributes == null && dialect == Dialect.FORGE && archive.contains(JarFile.MANIFEST_NAME)) {
			throw new ArchiveException("its MANIFEST.MF can't be read, or its first section is larger than 64 KiB");
		}
		return attributes;
	}

	/**
	 * What a jar's metadata and manifest say about it, in the platform's dialect.
	 *
	 * @param text     the file at {@link #metadataPath}
	 * @param manifest the main section of the jar's manifest, or null
	 * @param holds    whether the jar has a file of this name on its class path
	 */
	public ModFile parseMetadata(String text, Attributes manifest, Predicate<String> holds) throws MetadataException {
		return dialect.parse(text, manifest, holds, new Dialect.Game(minecraft, version, System.getProperty("java.version")));
	}

	/** The version of a mod language that a jar brings, as far as its whole manifest gives it; else null. */
	public String languageVersion(Manifest manifest, String provider) {
		return dialect.languageVersion(manifest, provider, version);
	}

	/**
	 * Whether a range takes what is there: the version itself, or one that the platform counts it as, as Forge's
	 * {@code VersionSupportMatrix} does.
	 *
	 * @param kind {@code mod} or {@code languageloader}
	 */
	public boolean inRange(String kind, String id, String range, String present) throws MetadataException {
		if (Versions.matches(range, present)) return true;
		for (String other : versionOverrides.getOrDefault(kind + "." + id, List.of())) {
			if (Versions.matches(range, other)) return true;
		}
		return false;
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

	private static Dialect dialect(Map<String, Object> json) throws JsonException {
		if (!json.containsKey("dialect")) return Dialect.NEOFORGE;
		for (Dialect dialect : Dialect.values()) {
			if (dialect.name().toLowerCase(Locale.ROOT).equals(json.get("dialect"))) return dialect;
		}
		throw new JsonException("The platform file names no dialect that is known: " + json.get("dialect"));
	}

	private static Map<String, List<String>> overrides(Map<String, Object> json) throws JsonException {
		if (!json.containsKey("versionOverrides")) return Map.of();
		if (!(json.get("versionOverrides") instanceof Map<?, ?> values)) throw new JsonException("The platform file's versionOverrides is no object");
		Map<String, List<String>> result = new TreeMap<>();
		for (Map.Entry<?, ?> entry : values.entrySet()) {
			if (!(entry.getValue() instanceof List<?> versions)) throw new JsonException("The versionOverrides of " + entry.getKey() + " are no list");
			result.put(String.valueOf(entry.getKey()), versions.stream().map(String::valueOf).toList());
		}
		return result;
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
