package net.neoforged.neoforge.internal;

/** In NeoForge's package for what isn't open outside it. */
public final class ServerStart extends CommonModLoader {
	private ServerStart() {
	}

	/** Constructs the mods and lets them register, on a dedicated server. */
	public static void begin() {
		beginServer(() -> { }, false);
	}

	/** Tells the mods the registries are complete and lets them set up. */
	public static void finish() {
		load(() -> { });
	}
}
