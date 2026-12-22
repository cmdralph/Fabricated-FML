package io.github.cmdralph.fabricatedfml.tools.seams;

import java.nio.charset.StandardCharsets;

/**
 * What a mod asks of the platform with data files alone, without a class. The folders are those of NeoForge 26.1 to 26.4:
 * DataMapLoader.PATH, LootModifierManager's folder and the two modifier registries, whose namespace Registries puts
 * before their path, and ConditionalOps.DEFAULT_CONDITIONS_KEY.
 */
enum DataFiles {
	DATA_MAPS("data_maps", "registries/datamaps/DataMapType"),
	LOOT_MODIFIERS("loot_modifiers", "common/loot/LootModifierManager"),
	BIOME_MODIFIERS("neoforge/biome_modifier", "common/world/BiomeModifier"),
	STRUCTURE_MODIFIERS("neoforge/structure_modifier", "common/world/StructureModifier"),
	/** A key in any data file, not a folder. */
	CONDITIONS("neoforge:conditions", "common/conditions/ICondition");

	private static final byte[] CONDITIONS_KEY = "\"neoforge:conditions\"".getBytes(StandardCharsets.UTF_8);

	private final String trigger;
	private final String reader;

	DataFiles(String trigger, String reader) {
		this.trigger = trigger;
		this.reader = "net/neoforged/neoforge/" + reader;
	}

	/** The folder or the key, as a seam's trigger names it. */
	String trigger() {
		return trigger;
	}

	/** The API class that reads them: they belong to the seam of its feature. */
	String reader() {
		return reader;
	}

	/** The row for them where no hook of that feature exists. */
	String row() {
		return "data:" + (this == CONDITIONS ? "conditions" : trigger.substring(trigger.indexOf('/') + 1));
	}

	/** Whether an entry is a data pack's JSON file, {@code data/<namespace>/...}. */
	static boolean isData(String entry) {
		return entry.startsWith("data/") && entry.endsWith(".json");
	}

	/** Which of them a data file is by where it lies; null for none. */
	static DataFiles at(String entry) {
		int namespace = entry.indexOf('/', "data/".length());
		if (namespace < 0) return null;
		for (DataFiles files : values()) {
			if (files != CONDITIONS && entry.startsWith(files.trigger + "/", namespace + 1)) return files;
		}
		return null;
	}

	/** Whether a data file has conditions. A search of its bytes: the key is all that is asked. */
	static boolean hasConditions(byte[] file) {
		for (int start = 0; start <= file.length - CONDITIONS_KEY.length; start++) {
			int matched = 0;
			while (matched < CONDITIONS_KEY.length && file[start + matched] == CONDITIONS_KEY[matched]) matched++;
			if (matched == CONDITIONS_KEY.length) return true;
		}
		return false;
	}
}
