package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.client.renderer.RenderType;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

/** What a client asks of mods as it starts, each thing once. */
final class SetupCheck {
	private static int stages;
	private static int providers;

	private SetupCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RenderLevelStageEvent.RegisterStageEvent.class, event -> {
			stages++;
			// Forge takes a render type once, so that a client that asked twice would not start.
			event.register(FfmlTest.id("stage"), RenderType.lines());
		});
		modBus.addListener(EventPriority.NORMAL, false, RegisterParticleProvidersEvent.class, event -> providers++);
		ClientChecks.atEnd("posted", () -> stages == 1 && providers == 1 ? null
				: "the level's stages were asked for " + stages + " times and the particle providers " + providers);
	}
}
