package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Stream;

import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

/**
 * NeoForge's layers of the HUD, each of which mods hear of once a frame, whether or not the game has something to draw for
 * it: a creative player has no hearts and no experience. {@code HudEvents} passes on what happens.
 */
public final class HudCheck {
	/** Drawn above the food. */
	static final Identifier OWN = Identifier.fromNamespaceAndPath(FfmlTest.ID, "own");
	/** Cancelled each time. */
	static final Identifier CANCELLED = Identifier.fromNamespaceAndPath(FfmlTest.ID, "cancelled");
	/** The game's layer that the mod wraps. */
	static final String WRAPPED = "experience_level";
	private static final String FIRST = "camera_overlays";

	private static final List<String> FRAME = new ArrayList<>();
	private static List<String> last = List.of();

	private HudCheck() {
	}

	static void before(Identifier layer) {
		if (layer.getPath().equals(FIRST)) {
			last = List.copyOf(FRAME);
			FRAME.clear();
		}
		FRAME.add("before " + layer.getPath());
	}

	static void draws(String layer) {
		FRAME.add("draws " + layer);
	}

	static void after(Identifier layer) {
		FRAME.add("after " + layer.getPath());
	}

	public static void check(Level level) {
		String problem = null;
		List<String> wanted = Stream.of(FIRST, "hotbar", "player_health", "armor_level", "vehicle_health", WRAPPED, "spectator_tooltip",
				"chat", OWN.getPath()).flatMap(layer -> Stream.of("before " + layer, "after " + layer)).toList();
		if (!last.containsAll(wanted)) {
			problem = "some of the layers were left out: " + last;
		} else if (new HashSet<>(last).size() != last.size()) {
			problem = "a layer came twice: " + last;
		} else if (!last.contains("draws " + OWN.getPath()) || !last.contains("draws " + WRAPPED)) {
			problem = "the layer of the mod or the one it wraps was not drawn: " + last;
		} else if (last.indexOf("draws " + OWN.getPath()) < last.indexOf("after food_level")) {
			problem = "the layer of the mod was drawn below the food: " + last;
		} else if (last.contains("draws " + CANCELLED.getPath()) || last.contains("after " + CANCELLED.getPath())) {
			problem = "a layer was drawn though that was cancelled";
		}
		Checks.report("hud", level, problem);
	}
}
