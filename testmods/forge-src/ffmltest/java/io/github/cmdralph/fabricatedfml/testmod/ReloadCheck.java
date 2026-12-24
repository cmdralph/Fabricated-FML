package io.github.cmdralph.fabricatedfml.testmod;

import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

/** A listener of the mod's hears of the client's resources being loaded, and finds the mod's own among them. */
final class ReloadCheck {
	private static volatile boolean loaded;
	private static volatile boolean found;

	private ReloadCheck() {
	}

	static void register(IEventBus modBus) {
		modBus.addListener(EventPriority.NORMAL, false, RegisterClientReloadListenersEvent.class,
				event -> event.registerReloadListener((ResourceManagerReloadListener) manager -> {
					found = manager.getResource(FfmlTest.id("textures/block/probe.png")).isPresent();
					loaded = true;
				}));
		ClientChecks.atEnd("reload", () -> !loaded ? "the mod's reload listener was never told"
				: found ? null : "the mod's reload listener did not find the mod's own texture");
	}
}
