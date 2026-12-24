package io.github.cmdralph.fabricatedfml.bridge;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the launch decided, for the runtime library, which starts once the game's classes can be loaded.
 *
 * @param runtime    the runtime library's own jar
 * @param mods       the original jars of the mods to load by the ids of their first mods, in the order that FML starts to sort
 *                   them from; {@link #GAME} and the platform are in it without a jar
 * @param fabricMods the installed Fabric mods, id to version, written as the platform does
 * @param packs      the ids of Fabric mods whose resources each replace those of the ones before: the runtime library's, then the mods'
 * @param languages  the mod languages the jars bring, one for each name
 * @param enumPlan   the constants to add to enums, as {@code EnumPlan} writes them
 */
public record LaunchState(boolean client, Path gameDir, String minecraft, String platformVersion, Path runtime, Map<String, Path> mods,
		Map<String, String> fabricMods, List<String> packs, List<Language> languages, String enumPlan) {
	public static final String GAME = "minecraft";
	private static volatile LaunchState current;

	/** @param provider the class that is the language, with the name and version that were read from it */
	public record Language(String name, String version, String provider) {
	}

	public LaunchState {
		mods = Collections.unmodifiableMap(new LinkedHashMap<>(mods));
		fabricMods = Map.copyOf(fabricMods);
		packs = List.copyOf(packs);
		languages = List.copyOf(languages);
	}

	static void set(LaunchState state) {
		current = state;
	}

	/** @throws IllegalStateException when no platform mod is installed, so nothing should have asked */
	public static LaunchState get() {
		LaunchState state = current;
		if (state == null) throw new IllegalStateException("Fabricated-FML loaded no mods");
		return state;
	}
}
