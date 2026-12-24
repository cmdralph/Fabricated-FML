package io.github.cmdralph.fabricatedfml.core.metadata;

import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.constant;
import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.listed;
import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.orElse;
import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.required;
import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.shown;
import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.string;
import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.tables;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.electronwill.nightconfig.core.UnmodifiableConfig;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.MixinConfig;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Ordering;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Side;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

/** Reads {@code neoforge.mods.toml} with the rules FML 11 to 13 apply to it (docs/RESEARCH.md, mod metadata). */
public final class ModsTomlParser {
	public static final String NEOFORGE_PATH = "META-INF/neoforge.mods.toml";
	public static final String DEFAULT_ACCESS_TRANSFORMER = "META-INF/accesstransformer.cfg";
	public static final int MAX_LENGTH = TomlEntries.MAX_LENGTH;
	/** Versions are searched and compared part by part; no real one comes near this. */
	static final int MAX_VERSION = 256;
	private static final Pattern MOD_ID = Pattern.compile("^(?=.{2,64}$)[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*$");
	static final Pattern VERSION = Pattern.compile("^\\d+.*");
	static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]*)}");
	static final String EVERY_VERSION = "";

	private ModsTomlParser() {
	}

	/** Whether NeoForge takes this for a mod id. It takes every id that Forge takes, and ids with dots. */
	public static boolean isModId(String id) {
		return MOD_ID.matcher(id).matches();
	}

	/** @param jarVersion the manifest's {@code Implementation-Version}, or null */
	public static ModFile parse(String text, String jarVersion) throws MetadataException {
		return TomlEntries.read(text, file -> read(file, jarVersion));
	}

	private static ModFile read(UnmodifiableConfig file, String jarVersion) throws MetadataException {
		String license = string(file, "license");
		if (license == null || license.isBlank()) throw new MetadataException("its mods.toml names no license, which the platform requires");
		String loader = string(file, "modLoader");
		String loaderVersion = string(file, "loaderVersion");
		if (loader == null && loaderVersion != null) throw new MetadataException("its mods.toml has a loaderVersion but no modLoader");
		UnmodifiableConfig properties = file.get(List.of("properties")) instanceof UnmodifiableConfig c ? c : null;
		List<Mod> mods = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (UnmodifiableConfig entry : tables(file, "mods")) {
			Mod mod = mod(file, entry, properties, jarVersion);
			// At once: two of one id would each take all its dependencies, and there may be thousands of both.
			if (!ids.add(mod.id())) throw new MetadataException("its mods.toml declares a mod id twice");
			mods.add(mod);
		}
		if (mods.isEmpty()) throw new MetadataException("its mods.toml declares no mod");
		List<String> transformers = new ArrayList<>();
		for (UnmodifiableConfig entry : listed(file, "accessTransformers")) {
			transformers.add(TomlEntries.path(required(entry, "file", "an access transformer")));
		}
		return new ModFile(loader == null || loader.equals("lowcodefml") ? "javafml" : loader, loaderVersion, license, mods,
				mixins(file), transformers.isEmpty() ? List.of(DEFAULT_ACCESS_TRANSFORMER) : transformers);
	}

	private static Mod mod(UnmodifiableConfig file, UnmodifiableConfig entry, UnmodifiableConfig properties, String jarVersion)
			throws MetadataException {
		String id = required(entry, "modId", "a mod");
		if (!isModId(id)) throw new MetadataException("'" + id + "' is no valid mod id");
		String declared = string(entry, "version");
		// Before the placeholders are looked for, which takes the square of the length where one is never closed.
		if (declared != null) bounded(declared.length(), id);
		String version = declared == null ? "1" : substitute(declared, properties, jarVersion, id);
		if (!VERSION.matcher(version).matches()) throw new MetadataException("the version '" + version + "' of " + id + " doesn't start with a number");
		List<Dependency> dependencies = new ArrayList<>();
		if (file.get(List.of("dependencies")) instanceof UnmodifiableConfig all) {
			for (UnmodifiableConfig one : tables(all, id)) dependencies.add(dependency(id, one));
		}
		return new Mod(id, version, orElse(string(entry, "displayName"), id), orElse(string(entry, "description"), ""),
				orElse(shown(entry, "authors"), ""), orElse(shown(entry, "displayURL"), orElse(string(entry, "modUrl"), "")),
				string(entry, "logoFile"), string(entry, "enumExtensions"), dependencies);
	}

	private static Dependency dependency(String owner, UnmodifiableConfig entry) throws MetadataException {
		String id = required(entry, "modId", "a dependency of " + owner);
		String type = orElse(string(entry, "type"), "required");
		String ordering = orElse(string(entry, "ordering"), "NONE");
		String side = orElse(string(entry, "side"), "BOTH");
		return new Dependency(id, constant(Type.class, type.toUpperCase(Locale.ROOT), type, "type of " + owner + "'s dependency " + id),
				orElse(string(entry, "versionRange"), EVERY_VERSION), orElse(string(entry, "reason"), ""),
				constant(Ordering.class, ordering, ordering, "ordering of " + owner + "'s dependency " + id),
				constant(Side.class, side, side, "side of " + owner + "'s dependency " + id));
	}

	private static List<MixinConfig> mixins(UnmodifiableConfig file) throws MetadataException {
		List<MixinConfig> configs = new ArrayList<>();
		for (UnmodifiableConfig entry : listed(file, "mixins")) {
			List<String> needed = new ArrayList<>();
			if (entry.get(List.of("requiredMods")) instanceof List<?> list) {
				for (Object id : list) {
					if (!(id instanceof String text)) throw new MetadataException("a mod that a mixin entry in its mods.toml requires is no text");
					needed.add(text);
				}
			}
			String behaviour = string(entry, "behaviorVersion");
			if (behaviour != null && behaviour.length() > MAX_VERSION) throw new MetadataException("a behaviorVersion in its mods.toml is too long");
			configs.add(new MixinConfig(required(entry, "config", "a mixin entry"), needed, behaviour));
		}
		return configs;
	}

	/** The value of a placeholder. A table's text would take the square of its depth to write, and is no version. */
	private static String value(String key, UnmodifiableConfig properties, String jarVersion, String id) throws MetadataException {
		if (key.equals("file.jarVersion")) return jarVersion == null ? "0.0NONE" : jarVersion;
		if (!key.startsWith("file.")) return key;
		return property(properties, key.substring("file.".length()), id);
	}

	static String property(UnmodifiableConfig properties, String name, String id) throws MetadataException {
		Object value = properties == null ? null : properties.get(List.of(name));
		if (value instanceof UnmodifiableConfig || value instanceof List<?>) throw new MetadataException("the version of " + id + " names a property that is no text");
		return String.valueOf(value);
	}

	private static String substitute(String text, UnmodifiableConfig properties, String jarVersion, String id) throws MetadataException {
		Matcher matcher = PLACEHOLDER.matcher(text);
		StringBuilder out = new StringBuilder();
		while (matcher.find()) {
			String value = value(matcher.group(1), properties, jarVersion, id);
			// Each may be as long as the file, and there may be many.
			bounded(out.length() + value.length(), id);
			matcher.appendReplacement(out, Matcher.quoteReplacement(value));
		}
		matcher.appendTail(out);
		bounded(out.length(), id);
		return out.toString();
	}

	static void bounded(int length, String id) throws MetadataException {
		if (length > MAX_VERSION) throw new MetadataException("the version of " + id + " is too long");
	}
}
