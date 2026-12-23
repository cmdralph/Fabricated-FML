package io.github.cmdralph.fabricatedfml.bridge;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * What the launch decided, for the runtime library, which starts once the game's classes can be loaded.
 *
 * @param runtime    the runtime library's own jar
 * @param mods       the original jars of the mods to load, in load order
 * @param fabricMods the installed Fabric mods, id to version, written as the platform does
 * @param enumPlan   the constants to add to enums, as {@code EnumPlan} writes them
 */
public record LaunchState(boolean client, Path gameDir, String minecraft, String platformVersion, Path runtime, List<Path> mods,
		Map<String, String> fabricMods, String enumPlan) {
	private static volatile LaunchState current;

	public LaunchState {
		mods = List.copyOf(mods);
		fabricMods = Map.copyOf(fabricMods);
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
