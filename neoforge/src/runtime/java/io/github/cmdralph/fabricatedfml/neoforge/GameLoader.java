package io.github.cmdralph.fabricatedfml.neoforge;

/**
 * Mods ask whether their class loader is NeoForge's, to tell the game from a test or a tool. Those questions arrive here
 * (see {@code typeChecks} in {@code platform.json}), as the loader of the game and its mods is Fabric's.
 */
public final class GameLoader {
	private GameLoader() {
	}

	public static boolean is(Object asked) {
		return asked != null && asked == GameLoader.class.getClassLoader();
	}
}
