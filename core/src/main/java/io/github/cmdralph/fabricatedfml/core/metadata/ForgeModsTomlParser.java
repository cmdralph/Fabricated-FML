package io.github.cmdralph.fabricatedfml.core.metadata;

import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.constant;
import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.orElse;
import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.required;
import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.shown;
import static io.github.cmdralph.fabricatedfml.core.metadata.TomlEntries.string;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.jar.Attributes;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.electronwill.nightconfig.core.UnmodifiableConfig;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Ordering;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Side;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

/**
 * Reads {@code mods.toml} as Forge 47 does, ported from its {@code ModFileInfo}, {@code ModInfo}, {@code ModFile} and
 * {@code StringSubstitutor}. Where Forge would stop the game, the jar is refused.
 */
final class ForgeModsTomlParser {
	private static final Pattern MOD_ID = Pattern.compile("[a-z][a-z0-9_]{1,63}");
	private static final Pattern NAMESPACE = Pattern.compile("[a-z][a-z0-9_.-]{1,63}");
	/** As much of a name that a mod chose as a message repeats. */
	private static final int SHOWN = 100;

	private final UnmodifiableConfig file;
	private final Attributes manifest;
	private final Dialect.Game game;
	private final String jarVersion;
	private UnmodifiableConfig properties;
	/** The first feature that a mod needs and the game lacks, in words; null while there is none. */
	private String lacking;

	private ForgeModsTomlParser(UnmodifiableConfig file, Attributes manifest, Dialect.Game game) {
		this.file = file;
		this.manifest = manifest;
		this.game = game;
		String version = manifest.getValue(Attributes.Name.IMPLEMENTATION_VERSION);
		this.jarVersion = version == null ? "0.0NONE" : version;
	}

	/** @param holds whether the jar has a file of this name on its class path */
	static ModFile parse(String text, Attributes manifest, Predicate<String> holds, Dialect.Game game) throws MetadataException {
		return TomlEntries.read(text, file -> new ForgeModsTomlParser(file, manifest, game).read(holds));
	}

	private ModFile read(Predicate<String> holds) throws MetadataException {
		String loader = needed("modLoader");
		String loaderVersion = needed("loaderVersion");
		String license = string(file, "license");
		if (license == null || license.isEmpty()) throw new MetadataException("its mods.toml names no license, which the platform requires");
		boolean clientSideOnly = flag(file, "clientSideOnly", false);
		// Forge reads these as what they are, and stops the game over one that isn't.
		flag(file, "showAsResourcePack", false);
		flag(file, "logoBlur", false);
		string(file, "issueTrackerURL");
		services();
		Object declared = file.get(List.of("properties"));
		if (declared != null && !(declared instanceof UnmodifiableConfig)) throw new MetadataException("'properties' in its mods.toml is no table");
		properties = (UnmodifiableConfig) declared;
		List<Mod> mods = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (UnmodifiableConfig entry : array(file, "mods", "mods")) {
			Mod mod = mod(entry);
			// At once: two of one id would each take all its dependencies, and there may be thousands of both.
			if (!ids.add(mod.id())) throw new MetadataException("its mods.toml declares a mod id twice");
			mods.add(mod);
		}
		if (mods.isEmpty()) throw new MetadataException("its mods.toml declares no mod");
		String refusal = ForgeManifest.problem(manifest);
		return new ModFile(loader, loaderVersion, license, mods, ForgeManifest.configs(manifest, holds), accessTransformers(holds),
				clientSideOnly, refusal == null ? lacking : refusal);
	}

	private String needed(String key) throws MetadataException {
		String value = string(file, key);
		if (value == null || value.isEmpty()) throw new MetadataException("its mods.toml names no " + key + ", which Forge requires");
		return value;
	}

	private Mod mod(UnmodifiableConfig entry) throws MetadataException {
		String id = required(entry, "modId", "a mod");
		if (!MOD_ID.matcher(id).matches()) {
			throw new MetadataException("'" + shorten(id) + "' is no valid mod id: Forge takes 2 to 64 of a to z, digits and _, starting with a letter");
		}
		String namespace = orElse(string(entry, "namespace"), id);
		if (!NAMESPACE.matcher(namespace).matches()) throw new MetadataException("'" + shorten(namespace) + "' is no valid namespace for " + id);
		String declared = string(entry, "version");
		// Before the placeholders are looked for, which takes the square of the length where one is never closed.
		if (declared != null) ModsTomlParser.bounded(declared.length(), id);
		String version = declared == null ? "1" : substitute(declared, id);
		if (!ModsTomlParser.VERSION.matcher(version).matches()) {
			throw new MetadataException("the version '" + version + "' of " + id + " doesn't start with a number");
		}
		List<Dependency> dependencies = new ArrayList<>();
		if (file.get(List.of("dependencies")) instanceof UnmodifiableConfig all) {
			for (UnmodifiableConfig one : array(all, id, "dependencies." + id)) dependencies.add(dependency(id, one));
		}
		features(id);
		table("modproperties", id);
		flag(entry, "logoBlur", false);
		string(entry, "updateJSONURL");
		String logo = string(entry, "logoFile");
		return new Mod(id, version, orElse(string(entry, "displayName"), id), orElse(string(entry, "description"), ""),
				orElse(shown(entry, "authors"), ""), orElse(shown(entry, "displayURL"), orElse(string(entry, "modUrl"), "")),
				logo == null ? string(file, "logoFile") : logo, null, dependencies);
	}

	private static Dependency dependency(String owner, UnmodifiableConfig entry) throws MetadataException {
		String id = required(entry, "modId", "a dependency of " + owner);
		if (entry.get(List.of("mandatory")) == null) {
			throw new MetadataException(owner + "'s dependency " + shorten(id) + " in its mods.toml doesn't say whether it is mandatory");
		}
		String ordering = orElse(string(entry, "ordering"), "NONE");
		String side = orElse(string(entry, "side"), "BOTH");
		return new Dependency(id, flag(entry, "mandatory", false) ? Type.REQUIRED : Type.OPTIONAL,
				orElse(string(entry, "versionRange"), ModsTomlParser.EVERY_VERSION), "",
				constant(Ordering.class, ordering, ordering, "ordering of " + owner + "'s dependency " + shorten(id)),
				constant(Side.class, side, side, "side of " + owner + "'s dependency " + shorten(id)));
	}

	private void services() throws MetadataException {
		Object value = file.get(List.of("services"));
		if (value == null) return;
		if (!(value instanceof List<?> list) || !list.isEmpty() && list.get(0) instanceof UnmodifiableConfig) {
			throw new MetadataException("'services' in its mods.toml is no list of names");
		}
	}

	/** The table {@code [<key>.<mod>]}, or null where the file has none. */
	private UnmodifiableConfig table(String key, String id) throws MetadataException {
		Object value = file.get(List.of(key, id));
		if (value == null || value instanceof UnmodifiableConfig) return (UnmodifiableConfig) value;
		throw new MetadataException("the " + key + " of " + id + " in its mods.toml are no table");
	}

	/**
	 * What {@code [features.<mod>]} asks of the game. Forge knows the Java and the OpenGL version; the latter is its own to
	 * check, on a client, when the game runs.
	 */
	private void features(String id) throws MetadataException {
		UnmodifiableConfig features = table("features", id);
		if (features == null) return;
		for (UnmodifiableConfig.Entry feature : features.entrySet()) {
			String name = feature.getKey();
			if (!(feature.getRawValue() instanceof String bound)) {
				throw new MetadataException("the feature " + shorten(name) + " of " + id + " in its mods.toml is no text");
			}
			if (name.equals("openGLVersion")) continue;
			String missing = null;
			if (!name.equals("javaVersion")) {
				missing = id + " needs the feature " + shorten(name) + ", which Forge doesn't have";
			} else if (bound.length() > ModsTomlParser.MAX_VERSION) {
				throw new MetadataException("the javaVersion that " + id + " needs is too long");
			} else if (!isJavaIn(bound, id)) {
				missing = id + " needs Java " + Versions.describe(bound) + ", but the game runs on Java " + game.java();
			}
			if (lacking == null) lacking = missing;
		}
	}

	private boolean isJavaIn(String range, String id) throws MetadataException {
		try {
			return Versions.matches(range, game.java());
		} catch (MetadataException e) {
			throw new MetadataException("the javaVersion that " + id + " needs is no version range", e);
		}
	}

	/**
	 * The files that {@code accessTransformers} lists. Where it is missing, or no list, Forge takes the default file if the
	 * jar has it; an empty list means none.
	 */
	private List<String> accessTransformers(Predicate<String> holds) throws MetadataException {
		Object value = file.get(List.of("accessTransformers"));
		if (!(value instanceof List<?> list) || !list.isEmpty() && list.get(0) instanceof UnmodifiableConfig) {
			String usual = ModsTomlParser.DEFAULT_ACCESS_TRANSFORMER;
			return holds.test(usual) ? List.of(usual) : List.of();
		}
		if (list.size() > TomlEntries.MAX_LISTED) {
			throw new MetadataException("its mods.toml lists more than " + TomlEntries.MAX_LISTED + " accessTransformers");
		}
		List<String> paths = new ArrayList<>();
		for (Object one : list) {
			if (!(one instanceof String path)) throw new MetadataException("an entry of accessTransformers in its mods.toml is no text");
			paths.add(resolved(path));
		}
		return paths;
	}

	/** Forge looks a path up in the jar's file system, which also resolves {@code .} and {@code ..} in it. */
	private static String resolved(String path) throws MetadataException {
		Deque<String> parts = new ArrayDeque<>();
		for (String part : TomlEntries.path(path).split("/")) {
			if (part.equals(".")) continue;
			if (!part.equals("..")) parts.addLast(part);
			else if (parts.pollLast() == null) throw new MetadataException("an entry of accessTransformers in its mods.toml leads out of the jar");
		}
		return String.join("/", parts);
	}

	private static boolean flag(UnmodifiableConfig config, String key, boolean other) throws MetadataException {
		Object value = config.get(List.of(key));
		if (value == null) return other;
		if (value instanceof Boolean flag) return flag;
		throw new MetadataException("'" + key + "' in its mods.toml is neither true nor false");
	}

	/** Forge takes a list of tables only, not one that stands alone. */
	private static List<UnmodifiableConfig> array(UnmodifiableConfig config, String key, String written) throws MetadataException {
		Object value = config.get(List.of(key));
		if (value != null && !(value instanceof List<?>)) {
			throw new MetadataException("its mods.toml writes [" + written + "], which Forge only takes as [[" + written + "]]");
		}
		return TomlEntries.tables(config, key);
	}

	private String substitute(String text, String id) throws MetadataException {
		Matcher matcher = ModsTomlParser.PLACEHOLDER.matcher(text);
		StringBuilder out = new StringBuilder();
		while (matcher.find()) {
			String value = value(matcher.group(1), id);
			if (value == null) value = matcher.group();
			// Each may be as long as the file, and there may be many.
			ModsTomlParser.bounded(out.length() + value.length(), id);
			matcher.appendReplacement(out, Matcher.quoteReplacement(value));
		}
		matcher.appendTail(out);
		ModsTomlParser.bounded(out.length(), id);
		return out.toString();
	}

	/**
	 * The value of a placeholder, or null where it stays as it is written. {@code ${name:-other}} gives {@code other} where
	 * the name has none, which only an unknown {@code global} one has.
	 */
	private String value(String written, String id) throws MetadataException {
		int fallback = written.indexOf(":-");
		String key = fallback < 0 ? written : written.substring(0, fallback);
		String[] parts = key.split("\\.");
		if (parts.length < 2) return key;
		if (parts[0].equals("global")) {
			if (parts[1].equals("mcVersion")) return game.minecraft();
			if (parts[1].equals("forgeVersion")) return game.platform();
			return fallback < 0 ? null : written.substring(fallback + 2);
		}
		if (!parts[0].equals("file")) return key;
		return parts[1].equals("jarVersion") ? jarVersion : ModsTomlParser.property(properties, parts[1], id);
	}

	static String shorten(String text) {
		return text.length() <= SHOWN ? text : text.substring(0, SHOWN) + "...";
	}
}
