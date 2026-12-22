package io.github.cmdralph.fabricatedfml.core.world;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import io.github.cmdralph.fabricatedfml.core.Lines;
import io.github.cmdralph.fabricatedfml.core.archive.AtomicFiles;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;
import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;

/**
 * The translated mods a world was last played with, in {@value #FILE} in its folder. Without one of them the game drops
 * what that mod put into the world, so it is compared before the world is opened.
 *
 * <p>A world may come from anywhere, so its record is read as carefully as a mod's files.
 */
public record WorldRecord(Map<String, Mod> mods) {
	public static final String FILE = "fabricated-fml-mods.json";
	private static final String MODS = "mods";
	private static final int MAX_TEXT = 100;
	/** Far more than anyone installs; a record from elsewhere may list any number, and each would be shown. */
	private static final int MAX_MODS = 4096;

	/** @param in the mod whose jar brought this one along, empty for a jar of its own */
	public record Mod(String name, String version, String in) {
		public Mod {
			name = Lines.clean(name, MAX_TEXT);
			version = Lines.clean(version, MAX_TEXT);
		}
	}

	/**
	 * A mod the world used that doesn't load now.
	 *
	 * @param reason why, empty when it isn't installed
	 * @param along  the names of the mods that came with it and are gone too
	 */
	public record Missing(String id, Mod mod, String reason, List<String> along) {
		public Missing {
			along = List.copyOf(along);
		}
	}

	public WorldRecord {
		mods = Map.copyOf(mods);
	}

	/**
	 * The record of a world, an empty one if it has none.
	 *
	 * @throws JsonException if the file is no record
	 */
	public static WorldRecord read(Path world) throws IOException, JsonException {
		Path file = world.resolve(FILE);
		if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return new WorldRecord(Map.of());
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new JsonException("it is not a file");
		if (Files.size(file) > Json.DEFAULT_MAX_LENGTH) throw new JsonException("it is larger than 1 MiB");
		if (!(Json.parseObject(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)).get(MODS) instanceof Map<?, ?> listed)) {
			throw new JsonException("it lists no mods");
		}
		if (listed.size() > MAX_MODS) throw new JsonException("it lists more than " + MAX_MODS + " mods");
		Map<String, Mod> mods = new TreeMap<>();
		for (Map.Entry<?, ?> one : listed.entrySet()) {
			String id = String.valueOf(one.getKey());
			if (!ModsTomlParser.isModId(id) || !(one.getValue() instanceof Map<?, ?> mod)) throw new JsonException("it lists something that is no mod");
			mods.put(id, new Mod(text(mod.get("name")), text(mod.get("version")), text(mod.get("in"))));
		}
		return new WorldRecord(mods);
	}

	private static String text(Object value) {
		return value instanceof String text ? text : "";
	}

	/** Replaces the world's record with this one, unless it says the same; a world that never used a mod gets none. */
	public void write(Path world) throws IOException {
		Path file = world.resolve(FILE);
		if (mods.isEmpty() && Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return;
		Map<String, Object> listed = new TreeMap<>();
		mods.forEach((id, mod) -> listed.put(id, new TreeMap<>(Map.of("name", mod.name(), "version", mod.version(), "in", mod.in()))));
		byte[] text = Json.write(Map.of(MODS, listed), true).getBytes(StandardCharsets.UTF_8);
		if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) == text.length
				&& Arrays.equals(Files.readAllBytes(file), text)) return;
		AtomicFiles.writeAtomically(file, text, world);
	}

	/**
	 * The mods the world needs and doesn't get, by id. A bundled mod is named with the one that brought it, when that is
	 * gone too. When that one still loads, the bundled mod is only missed if it is there but disabled or unreadable: whether a mod still
	 * brings another along is up to its author. The Fabric build of a mod is another matter, since nobody meant it to
	 * replace what the platform's build brought.
	 */
	public List<Missing> missing(InstalledNow now) {
		List<Missing> missing = new ArrayList<>();
		Map<String, Mod> sorted = new TreeMap<>(mods);
		Map<String, List<String>> along = new HashMap<>();
		sorted.forEach((id, mod) -> {
			if (!now.has(id)) along.computeIfAbsent(mod.in(), holder -> new ArrayList<>()).add(mod.name().isEmpty() ? id : mod.name());
		});
		sorted.forEach((id, mod) -> {
			if (now.has(id)) return;
			String reason = now.disabled().get(id);
			boolean broughtAlong = mods.containsKey(mod.in())
					&& (now.mods().containsKey(mod.in()) ? !now.partial().contains(mod.in()) : !now.has(mod.in()));
			if (reason != null || !broughtAlong) missing.add(new Missing(id, mod, reason == null ? "" : reason, along.getOrDefault(id, List.of())));
		});
		return missing;
	}

	/** This record with what another one lists besides. */
	public WorldRecord and(WorldRecord other) {
		Map<String, Mod> both = new TreeMap<>(other.mods);
		both.putAll(mods);
		return new WorldRecord(both);
	}
}
