package io.github.cmdralph.fabricatedfml.neoforge;

import java.util.ArrayList;
import java.util.List;

/**
 * The game's tables of model types, sprite sources and the like, which NeoForge offers to the mods as it fills them. It
 * fills them after it has loaded the mods. On Fabric the game does that before, so the offer waits.
 */
public final class ClientTables {
	private static final List<Runnable> OFFERS = new ArrayList<>();

	private ClientTables() {
	}

	public static void afterMods(Runnable offer) {
		OFFERS.add(offer);
	}

	/** The mods are there, and no resource that names an entry is read yet. */
	public static void offer() {
		OFFERS.forEach(Runnable::run);
		OFFERS.clear();
	}
}
