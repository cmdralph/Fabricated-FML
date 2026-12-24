package io.github.cmdralph.fabricatedfml.guard;

import java.io.IOException;
import java.nio.file.Path;

import io.github.cmdralph.fabricatedfml.bridge.GameWorked;
import io.github.cmdralph.fabricatedfml.bridge.WorldGuard;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.LoggerFactory;

/** Notes in each world which translated mods it is played with. */
public final class WorldRecorder implements ModInitializer {
	private interface Step {
		void run(Path world) throws IOException;
	}

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTING.register(server -> note(server, WorldGuard.get()::starting));
		ServerLifecycleEvents.SERVER_STARTED.register(server -> note(server, WorldGuard.get()::started));
		// One that crashes stops too, but nothing told it to. Of a client's own server ClientClosing knows more.
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			if (server.isDedicatedServer() && !server.isRunning()) GameWorked.note();
		});
	}

	private static void note(MinecraftServer server, Step step) {
		try {
			step.run(server.getWorldPath(LevelResource.ROOT));
		} catch (IOException e) {
			LoggerFactory.getLogger("Fabricated-FML").error("Could not note this world's mods; nothing may warn when one is missing later", e);
		}
	}
}
