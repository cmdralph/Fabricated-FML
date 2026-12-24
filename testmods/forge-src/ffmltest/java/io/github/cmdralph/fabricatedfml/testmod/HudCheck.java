package io.github.cmdralph.fabricatedfml.testmod;

import java.util.ArrayList;
import java.util.List;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/**
 * The parts of the HUD, each of which mods hear of once a frame, whether or not the game has something to draw for it,
 * with one of the mod's own above the food and one that the mod cancels.
 */
final class HudCheck {
	private static final String OWN = FfmlTest.ID + ":own";
	private static final String CANCELLED = FfmlTest.ID + ":cancelled";

	private static final List<String> FRAME = new ArrayList<>();
	private static List<String> last = List.of();

	private HudCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterGuiOverlaysEvent.class, event -> {
			event.registerAbove(VanillaGuiOverlay.FOOD_LEVEL.id(), "own",
					(gui, graphics, partialTick, width, height) -> FRAME.add("draws " + OWN));
			event.registerAboveAll("cancelled",
					(gui, graphics, partialTick, width, height) -> FRAME.add("draws " + CANCELLED));
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderGuiEvent.Pre.class, event -> FRAME.clear());
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderGuiOverlayEvent.Pre.class, event -> {
			String id = event.getOverlay().id().toString();
			FRAME.add("before " + id);
			if (id.equals(CANCELLED)) event.setCanceled(true);
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderGuiOverlayEvent.Post.class,
				event -> FRAME.add("after " + event.getOverlay().id()));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderGuiEvent.Post.class,
				event -> last = List.copyOf(FRAME));
		ClientChecks.atEnd("hud", HudCheck::judge);
	}

	private static @Nullable String judge() {
		if (last.isEmpty()) return "RenderGuiEvent.Post never came after the parts of a frame";
		for (VanillaGuiOverlay part : VanillaGuiOverlay.values()) {
			for (String line : List.of("before " + part.id(), "after " + part.id())) {
				int times = (int) last.stream().filter(line::equals).count();
				if (times != 1) return "in one frame \"" + line + "\" came " + times + " times";
			}
		}
		if (!last.contains("draws " + OWN) || !last.contains("before " + OWN) || !last.contains("after " + OWN)) {
			return "the mod's part was not drawn, or not told of: " + last;
		}
		if (last.indexOf("draws " + OWN) < last.indexOf("after " + VanillaGuiOverlay.FOOD_LEVEL.id())) {
			return "the mod's part was drawn below the food: " + last;
		}
		if (!last.contains("before " + CANCELLED) || last.contains("draws " + CANCELLED) || last.contains("after " + CANCELLED)) {
			return "the part that was cancelled was drawn, or never asked about: " + last;
		}
		return null;
	}
}
