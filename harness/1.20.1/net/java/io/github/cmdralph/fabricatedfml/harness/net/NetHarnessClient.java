package io.github.cmdralph.fabricatedfml.harness.net;

import java.util.concurrent.CompletableFuture;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.CommonLifecycleEvents;

/** Sends the large packet back as it came, and looks for the tag once the server's tags are there, after it joined. */
public final class NetHarnessClient implements ClientModInitializer {
	private static boolean joining;

	@Override
	public void onInitializeClient() {
		ClientLoginNetworking.registerGlobalReceiver(NetHarness.LARGE, (client, listener, buffer, onSent) -> {
			NetHarness.report("client", buffer);
			return CompletableFuture.completedFuture(NetHarness.large());
		});
		ClientPlayConnectionEvents.INIT.register((listener, client) -> joining = true);
		CommonLifecycleEvents.TAGS_LOADED.register((registries, client) -> {
			// They come again whenever the server loads its data anew.
			if (!client || !joining) return;
			joining = false;
			boolean tagged = registries.registry(NetHarness.THINGS)
					.flatMap(things -> things.getTag(NetHarness.MARKED))
					.map(tag -> tag.stream().anyMatch(thing -> thing.is(NetHarness.FIRST)))
					.orElse(false);
			NetHarness.LOGGER.info(tagged ? "HARNESS tag arrived" : "HARNESS tag is missing");
		});
	}
}
