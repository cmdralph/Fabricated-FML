package io.github.cmdralph.fabricatedfml.testmod;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/** Layers of the HUD under the names they have up to 26.3. */
final class HudEvents {
	private HudEvents() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(RegisterGuiLayersEvent.class, event -> {
			event.registerAbove(VanillaGuiLayers.FOOD_LEVEL, HudCheck.OWN, (graphics, delta) -> HudCheck.draws(HudCheck.OWN.getPath()));
			event.registerAboveAll(HudCheck.CANCELLED, (graphics, delta) -> HudCheck.draws(HudCheck.CANCELLED.getPath()));
			event.wrapLayer(VanillaGuiLayers.EXPERIENCE_LEVEL, game -> (graphics, delta) -> {
				HudCheck.draws(HudCheck.WRAPPED);
				game.render(graphics, delta);
			});
		});
		NeoForge.EVENT_BUS.addListener(RenderGuiLayerEvent.Pre.class, event -> {
			HudCheck.before(event.getName());

			if (event.getName().equals(HudCheck.CANCELLED)) {
				event.setCanceled(true);
			}
		});
		NeoForge.EVENT_BUS.addListener(RenderGuiLayerEvent.Post.class, event -> HudCheck.after(event.getName()));
	}
}
