package io.github.cmdralph.fabricatedfml.testmod;

import net.neoforged.neoforge.client.event.ExtractBlockScreenEffectEvent;
import net.neoforged.neoforge.common.NeoForge;

/** NeoForge's event on what covers the screen, which is this one on these versions. */
final class ScreenEffectEvents {
	private ScreenEffectEvents() {
	}

	static void register() {
		NeoForge.EVENT_BUS.addListener(ExtractBlockScreenEffectEvent.class, event -> {
			if (RenderCheck.covers(event.getOverlayType().name(), event.getState(), event.getPos())) {
				event.setCanceled(true);
			}
		});
	}
}
