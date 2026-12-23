package io.github.cmdralph.fabricatedfml.core.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import io.github.cmdralph.fabricatedfml.core.archive.AtomicFiles;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The player's settings, in {@code config/fabricated-fml.json}: JSON with comments, which {@link Json} reads already and
 * which holds lists without rules of its own.
 *
 * <p>A file that is there is never written to, so settings this version doesn't know stay in it. Nothing wrong with it
 * stops the game.
 */
public final class Config {
	public static final String FILE_NAME = "fabricated-fml.json";
	private static final int DEFAULT_UNUSED_LAUNCHES = 5;
	private static final int MAX_UNUSED_LAUNCHES = 1000;
	private static final int MAX_LENGTH = Json.DEFAULT_MAX_LENGTH;
	private static final String DISABLED = "disabledMods";
	private static final String CONFIRMED = "confirmedMissingMods";
	private static final String UNUSED = "cacheUnusedLaunches";
	private static final String ALL_HOOKS = "allHooks";
	private static final String TEMPLATE = """
			// Settings of Fabricated-FML. Delete this file to get the defaults back.
			{
				// Ids of NeoForge or Forge mods that must not load, e.g. ["examplemod"].
				"disabledMods": [],
				// Ids of mods a world used and that are now gone on purpose. A dedicated server doesn't start such a world
				// until they are listed here.
				"confirmedMissingMods": [],
				// Translated mods that weren't used for this many launches are deleted from the cache (1 to 1000).
				"cacheUnusedLaunches": 5,
				// Changes the game in every place NeoForge or Forge does, not only where the installed mods were seen to need it.
				// Worth a try when one of their mods doesn't do all it should.
				"allHooks": false
			}
			""";

	/** A config and what was wrong with its file, for the player. */
	public record Loaded(Config config, List<String> warnings) {
		public Loaded {
			warnings = List.copyOf(warnings);
		}
	}

	private final List<String> disabledMods;
	private final List<String> confirmedMissingMods;
	private final int cacheUnusedLaunches;
	private final boolean allHooks;

	private Config(List<String> disabledMods, List<String> confirmedMissingMods, int cacheUnusedLaunches, boolean allHooks) {
		this.disabledMods = List.copyOf(disabledMods);
		this.confirmedMissingMods = List.copyOf(confirmedMissingMods);
		this.cacheUnusedLaunches = cacheUnusedLaunches;
		this.allHooks = allHooks;
	}

	/** Sorted, each once. */
	public List<String> disabledMods() {
		return disabledMods;
	}

	/** Sorted, each once. */
	public List<String> confirmedMissingMods() {
		return confirmedMissingMods;
	}

	public int cacheUnusedLaunches() {
		return cacheUnusedLaunches;
	}

	/** Whether every hook loads, needed or not. */
	public boolean allHooks() {
		return allHooks;
	}

	/** Only what changes translation: which mods are there for others to be translated against. */
	public String fingerprint() {
		return Json.write(Map.of(DISABLED, disabledMods), false);
	}

	/** Reads the file, or writes the commented default when there is none. */
	public static Loaded load(Path file) {
		List<String> warnings = new ArrayList<>();
		if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
			try {
				Path parent = file.toAbsolutePath().getParent();
				Files.createDirectories(parent);
				AtomicFiles.writeAtomically(file, TEMPLATE.getBytes(StandardCharsets.UTF_8), parent);
			} catch (IOException e) {
				warnings.add("Could not create " + file.getFileName() + " (" + e.getClass().getSimpleName() + ")");
			}
			return new Loaded(defaults(), warnings);
		}
		Map<String, Object> root;
		try {
			if (Files.size(file) > MAX_LENGTH) throw new JsonException("it is larger than 1 MiB");
			root = Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
		} catch (IOException e) {
			warnings.add("Could not read " + file.getFileName() + " (" + e.getClass().getSimpleName() + "); using the defaults");
			return new Loaded(defaults(), warnings);
		} catch (JsonException e) {
			warnings.add(file.getFileName() + " is broken, using the defaults: " + e.getMessage());
			return new Loaded(defaults(), warnings);
		}
		for (String key : root.keySet()) {
			if (!Set.of(DISABLED, CONFIRMED, UNUSED, ALL_HOOKS).contains(key)) warnings.add("Unknown setting " + key + " ignored");
		}
		return new Loaded(new Config(ids(root, DISABLED, warnings), ids(root, CONFIRMED, warnings), unused(root, warnings), allHooks(root, warnings)),
				warnings);
	}

	private static Config defaults() {
		return new Config(List.of(), List.of(), DEFAULT_UNUSED_LAUNCHES, false);
	}

	private static List<String> ids(Map<String, Object> root, String key, List<String> warnings) {
		Object value = root.get(key);
		if (value == null) return List.of();
		if (!(value instanceof List<?> list)) {
			warnings.add(key + " must be a list of mod ids; ignored");
			return List.of();
		}
		Set<String> ids = new TreeSet<>();
		for (Object one : list) {
			if (one instanceof String id) ids.add(id);
			else warnings.add(key + " must only hold mod ids; ignored " + one);
		}
		return List.copyOf(ids);
	}

	private static int unused(Map<String, Object> root, List<String> warnings) {
		Object value = root.get(UNUSED);
		if (value == null) return DEFAULT_UNUSED_LAUNCHES;
		if (value instanceof BigDecimal number && number.compareTo(BigDecimal.ONE) >= 0
				&& number.compareTo(BigDecimal.valueOf(MAX_UNUSED_LAUNCHES)) <= 0 && number.stripTrailingZeros().scale() <= 0) {
			return number.intValueExact();
		}
		warnings.add(UNUSED + " must be a whole number from 1 to " + MAX_UNUSED_LAUNCHES + "; using " + DEFAULT_UNUSED_LAUNCHES);
		return DEFAULT_UNUSED_LAUNCHES;
	}

	private static boolean allHooks(Map<String, Object> root, List<String> warnings) {
		Object value = root.get(ALL_HOOKS);
		if (value instanceof Boolean all) return all;
		if (value != null) warnings.add(ALL_HOOKS + " must be true or false; using false");
		return false;
	}
}
