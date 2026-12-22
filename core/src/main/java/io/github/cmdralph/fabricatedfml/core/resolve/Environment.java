package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import io.github.cmdralph.fabricatedfml.core.metadata.ModsTomlParser;

/**
 * What is there besides the candidates.
 *
 * @param provided id to version of the game, the platform and its language loader
 * @param fabric   id to version of the installed Fabric mods; an id with a dash is there with an underscore too
 * @param loaders  language loader name to version
 */
public record Environment(boolean client, Map<String, String> provided, Map<String, String> fabric, Map<String, String> loaders) {
	/** The version of a jar that names none; FML takes it to be in every range. */
	static final String NO_VERSION = "0.0NONE";

	public Environment {
		provided = Map.copyOf(provided);
		// The platform allows no dash in an id, so my-lib of Fabric is my_lib there.
		Map<String, String> both = new HashMap<>(fabric);
		new TreeMap<>(fabric).forEach((id, version) -> both.putIfAbsent(id.replace('-', '_'), version));
		fabric = Map.copyOf(both);
		loaders = Map.copyOf(loaders);
	}

	/** The version of the Fabric mod that stands for a mod of the platform, as Fabric writes it, or null. */
	String fabricVersion(String id) {
		String version = fabric.get(id);
		// The one other way in which an id of the platform is written differently on Fabric.
		return version == null ? fabric.get(id.replace('.', '-')) : version;
	}

	/** The Fabric mods as the platform lists mods: under ids it accepts, with versions it can compare. */
	public Map<String, String> fabricMods() {
		Map<String, String> mods = new TreeMap<>();
		fabric.forEach((id, version) -> {
			if (ModsTomlParser.isModId(id)) mods.put(id, comparable(version));
		});
		return mods;
	}

	/**
	 * A Fabric mod's version for the platform to compare: Fabric's are semantic ones, where what follows a plus doesn't
	 * count, and one that starts with no digit can't be compared, so it is in every range.
	 */
	static String comparable(String fabricVersion) {
		int build = fabricVersion.indexOf('+');
		String version = build < 0 ? fabricVersion : fabricVersion.substring(0, build);
		return version.isEmpty() || version.charAt(0) < '0' || version.charAt(0) > '9' ? NO_VERSION : version;
	}
}
