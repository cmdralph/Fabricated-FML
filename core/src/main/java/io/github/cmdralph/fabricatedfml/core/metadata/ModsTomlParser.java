package io.github.cmdralph.fabricatedfml.core.metadata;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlParser;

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
	/** No real file comes near this; the parser is recursive and reads untrusted text. */
	private static final int MAX_LENGTH = 1 << 20;
	private static final int MAX_NESTING = 64;
	private static final Pattern MOD_ID = Pattern.compile("^(?=.{2,64}$)[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*$");
	private static final Pattern VERSION = Pattern.compile("^\\d+.*");
	private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]*)}");
	private static final String EVERY_VERSION = "";

	private ModsTomlParser() {
	}

	public static boolean isModId(String id) {
		return MOD_ID.matcher(id).matches();
	}

	/** @param jarVersion the manifest's {@code Implementation-Version}, or null */
	public static ModFile parse(String text, String jarVersion) throws MetadataException {
		if (text.length() > MAX_LENGTH) throw new MetadataException("its mods.toml is larger than 1 MiB");
		if (nesting(text) > MAX_NESTING) throw new MetadataException("its mods.toml nests values too deeply");
		try {
			return read(new TomlParser().parse(text), jarVersion);
		} catch (RuntimeException | StackOverflowError e) {
			throw new MetadataException("its mods.toml can't be read: " + e.getMessage(), e);
		}
	}

	private static ModFile read(UnmodifiableConfig file, String jarVersion) throws MetadataException {
		String license = string(file, "license");
		if (license == null || license.isBlank()) throw new MetadataException("its mods.toml names no license, which the platform requires");
		String loader = string(file, "modLoader");
		String loaderVersion = string(file, "loaderVersion");
		if (loader == null && loaderVersion != null) throw new MetadataException("its mods.toml has a loaderVersion but no modLoader");
		UnmodifiableConfig properties = file.get(List.of("properties")) instanceof UnmodifiableConfig c ? c : null;
		List<Mod> mods = new ArrayList<>();
		for (UnmodifiableConfig entry : tables(file, "mods")) mods.add(mod(file, entry, properties, jarVersion));
		if (mods.isEmpty()) throw new MetadataException("its mods.toml declares no mod");
		if (mods.stream().map(Mod::id).distinct().count() != mods.size()) throw new MetadataException("its mods.toml declares a mod id twice");
		List<String> transformers = new ArrayList<>();
		for (UnmodifiableConfig entry : tables(file, "accessTransformers")) transformers.add(required(entry, "file", "an access transformer"));
		return new ModFile(loader == null || loader.equals("lowcodefml") ? "javafml" : loader, loaderVersion, license, mods,
				mixins(file), transformers.isEmpty() ? List.of(DEFAULT_ACCESS_TRANSFORMER) : transformers);
	}

	private static Mod mod(UnmodifiableConfig file, UnmodifiableConfig entry, UnmodifiableConfig properties, String jarVersion)
			throws MetadataException {
		String id = required(entry, "modId", "a mod");
		if (!isModId(id)) throw new MetadataException("'" + id + "' is no valid mod id");
		String declared = string(entry, "version");
		String version = declared == null ? "1" : substitute(declared, key -> {
			if (key.equals("file.jarVersion")) return jarVersion == null ? "0.0NONE" : jarVersion;
			if (key.startsWith("file.")) {
				Object value = properties == null ? null : properties.get(List.of(key.substring("file.".length())));
				return String.valueOf(value);
			}
			return key;
		});
		if (!VERSION.matcher(version).matches()) throw new MetadataException("the version '" + version + "' of " + id + " doesn't start with a number");
		List<Dependency> dependencies = new ArrayList<>();
		if (file.get(List.of("dependencies")) instanceof UnmodifiableConfig all) {
			for (UnmodifiableConfig one : tables(all, id)) dependencies.add(dependency(id, one));
		}
		return new Mod(id, version, orElse(string(entry, "displayName"), id), orElse(string(entry, "description"), ""),
				orElse(string(entry, "authors"), ""), orElse(string(entry, "displayURL"), orElse(string(entry, "modUrl"), "")),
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
		for (UnmodifiableConfig entry : tables(file, "mixins")) {
			List<String> needed = new ArrayList<>();
			if (entry.get(List.of("requiredMods")) instanceof List<?> list) list.forEach(id -> needed.add(String.valueOf(id)));
			configs.add(new MixinConfig(required(entry, "config", "a mixin entry"), needed, string(entry, "behaviorVersion")));
		}
		return configs;
	}

	private static <E extends Enum<E>> E constant(Class<E> type, String name, String written, String what) throws MetadataException {
		try {
			return Enum.valueOf(type, name);
		} catch (IllegalArgumentException e) {
			throw new MetadataException("'" + written + "' is no " + what, e);
		}
	}

	private static List<UnmodifiableConfig> tables(UnmodifiableConfig config, String key) throws MetadataException {
		Object value = config.get(List.of(key));
		if (value == null) return List.of();
		List<UnmodifiableConfig> tables = new ArrayList<>();
		for (Object one : value instanceof List<?> list ? list : List.of(value)) {
			if (!(one instanceof UnmodifiableConfig table)) throw new MetadataException("'" + key + "' in its mods.toml is no table");
			tables.add(table);
		}
		return tables;
	}

	private static String required(UnmodifiableConfig entry, String key, String what) throws MetadataException {
		String value = string(entry, key);
		if (value == null || value.isEmpty()) throw new MetadataException(what + " in its mods.toml has no " + key);
		return value;
	}

	private static String string(UnmodifiableConfig config, String key) throws MetadataException {
		Object value = config.get(List.of(key));
		if (value == null || value instanceof String) return (String) value;
		throw new MetadataException("'" + key + "' in its mods.toml is no text");
	}

	private static String orElse(String value, String other) {
		return value == null ? other : value;
	}

	private static String substitute(String text, Function<String, String> values) {
		Matcher matcher = PLACEHOLDER.matcher(text);
		StringBuilder out = new StringBuilder();
		while (matcher.find()) matcher.appendReplacement(out, Matcher.quoteReplacement(values.apply(matcher.group(1))));
		return matcher.appendTail(out).toString();
	}

	/** An upper bound of how deep arrays and inline tables nest: brackets in strings count too, which only makes it stricter. */
	private static int nesting(String text) {
		int depth = 0;
		int deepest = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '[' || c == '{') deepest = Math.max(deepest, ++depth);
			else if (c == ']' || c == '}') depth = Math.max(0, depth - 1);
		}
		return deepest;
	}
}
