package io.github.cmdralph.fabricatedfml.guard;

import io.github.cmdralph.fabricatedfml.bridge.GameWorked;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

/** A client that is closed, which one that crashes isn't, has worked. If a world is open, that has to be closed well too. */
public final class ClientClosing implements ClientModInitializer {
	private static volatile boolean closing;

	@Override
	public void onInitializeClient() {
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			if (client.getSingleplayerServer() == null) GameWorked.note();
			else closing = true;
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			if (closing && !server.isRunning()) GameWorked.note();
		});
	}
}
