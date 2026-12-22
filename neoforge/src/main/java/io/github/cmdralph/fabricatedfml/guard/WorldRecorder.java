package io.github.cmdralph.fabricatedfml.guard;

import java.io.IOException;

import io.github.cmdralph.fabricatedfml.bridge.WorldGuard;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Notes in each world which translated mods it is played with, before any of them can write into it. */
public final class WorldRecorder implements ModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("Fabricated-FML");

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTING.register(server -> {
			try {
				WorldGuard.get().record(server.getWorldPath(LevelResource.ROOT));
			} catch (IOException e) {
				LOGGER.error("Could not note this world's mods; nothing will warn when one is missing later", e);
			}
		});
	}
}
