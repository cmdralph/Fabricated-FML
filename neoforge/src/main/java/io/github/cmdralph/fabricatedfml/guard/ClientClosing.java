package io.github.cmdralph.fabricatedfml.guard;

import io.github.cmdralph.fabricatedfml.bridge.GameWorked;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;

/** A client that is closed, which one that crashes isn't, has worked, though no world may have been opened in it. */
public final class ClientClosing implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> GameWorked.note());
	}
}
