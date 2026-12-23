package io.github.cmdralph.fabricatedfml.testmod;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.event.RenderHudLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaHudLayers;
import net.neoforged.neoforge.common.NeoForge;

/** Layers of the HUD under the names they have from 26.4 on. */
final class HudEvents {
	private HudEvents() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(RegisterHudLayersEvent.class, event -> {
			event.registerAbove(VanillaHudLayers.FOOD_LEVEL, HudCheck.OWN, graphics -> HudCheck.draws(HudCheck.OWN.getPath()));
			event.registerAboveAll(HudCheck.CANCELLED, graphics -> HudCheck.draws(HudCheck.CANCELLED.getPath()));
			event.wrapLayer(VanillaHudLayers.EXPERIENCE_LEVEL, game -> graphics -> {
				HudCheck.draws(HudCheck.WRAPPED);
				game.render(graphics);
			});
		});
		NeoForge.EVENT_BUS.addListener(RenderHudLayerEvent.Pre.class, event -> {
			HudCheck.before(event.getName());

			if (event.getName().equals(HudCheck.CANCELLED)) {
				event.setCanceled(true);
			}
		});
		NeoForge.EVENT_BUS.addListener(RenderHudLayerEvent.Post.class, event -> HudCheck.after(event.getName()));
	}
}
