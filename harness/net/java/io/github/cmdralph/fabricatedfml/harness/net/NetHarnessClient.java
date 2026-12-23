package io.github.cmdralph.fabricatedfml.harness.net;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

/** Sends the large payload back as it came, and in the world looks for the tag. */
public final class NetHarnessClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientConfigurationNetworking.registerGlobalReceiver(NetHarness.Large.TYPE, (payload, context) -> {
			payload.report("client");
			context.responseSender().sendPacket(payload);
		});
		ClientPlayConnectionEvents.JOIN.register((listener, sender, client) -> {
			boolean tagged = listener.registryAccess().lookup(NetHarness.THINGS)
					.flatMap(things -> things.get(NetHarness.MARKED))
					.map(tag -> tag.stream().anyMatch(thing -> thing.is(NetHarness.FIRST)))
					.orElse(false);
			NetHarness.LOGGER.info(tagged ? "HARNESS tag arrived" : "HARNESS tag is missing");
		});
	}
}
