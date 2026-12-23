package io.github.cmdralph.fabricatedfml.neoforge.network;

import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import io.github.cmdralph.fabricatedfml.neoforge.mixin.network.ServerConfigurationAccess;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.networking.v1.FabricServerConfigurationPacketListenerImpl;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.minecraft.resources.Identifier;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.neoforge.network.ConfigurationInitialization;
import net.neoforged.neoforge.network.payload.ModdedNetworkQueryComponent;
import net.neoforged.neoforge.network.payload.ModdedNetworkQueryPayload;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * NeoForge's handshake with a client, beside Fabric's. NeoForge asks for the client's channels and waits for the answer
 * to a ping before it configures anything; here that is a task that Fabric API runs before all others.
 */
public final class Negotiation {
	private static final ConfigurationTask.Type TYPE = new ConfigurationTask.Type("fabricated-fml:neoforge_channels");
	/**
	 * Before Fabric API's own tasks, its registry sync among them: what a client is sent depends on whether it answers
	 * as a NeoForge client does.
	 */
	private static final Identifier FIRST = Identifier.fromNamespaceAndPath("fabricated-fml", "neoforge_channels");

	private Negotiation() {
	}

	public static void register() {
		ServerConfigurationConnectionEvents.BEFORE_CONFIGURE.addPhaseOrdering(FIRST, Event.DEFAULT_PHASE);
		ServerConfigurationConnectionEvents.BEFORE_CONFIGURE.register(FIRST,
				(listener, server) -> tasks(listener).addTask(new Query()));
		ServerConfigurationConnectionEvents.CONFIGURE.register((listener, server) ->
				ConfigurationInitialization.configureEarlyTasks(listener, tasks(listener)::addTask));
	}

	private static FabricServerConfigurationPacketListenerImpl tasks(ServerConfigurationPacketListenerImpl listener) {
		return (FabricServerConfigurationPacketListenerImpl) listener;
	}

	/**
	 * Takes the place of the call that configures a connection in NeoForge's answer to the pong. A client can send that
	 * pong at any time, so only the task that waits for it is finished.
	 */
	public static void negotiated(ServerConfigurationPacketListenerImpl listener) {
		ConfigurationTask task = ((ServerConfigurationAccess) listener).ffml$currentTask();
		if (task != null && task.type() == TYPE && listener.isAcceptingMessages()) tasks(listener).completeTask(TYPE);
	}

	/**
	 * Takes the place of the call that sets a connection up. NeoForge makes it once more at the end for a client that isn't
	 * its own, in case that was quicker than the handshake, and sends it NeoForge's payloads; here the handshake is over by
	 * then, and such a client gets nothing it can't read.
	 */
	public static void initialize(ServerConfigurationPacketListener listener, Map<ConnectionProtocol, Set<ModdedNetworkQueryComponent>> channels) {
		if (listener.getConnectionType().isNeoForge()) NetworkRegistry.initializeNeoForgeConnection(listener, channels);
	}

	private record Query() implements ConfigurationTask {
		@Override
		public void start(Consumer<Packet<?>> sender) {
			sender.accept(new ClientboundCustomPayloadPacket(new ModdedNetworkQueryPayload(Map.of())));
			sender.accept(new ClientboundPingPacket(0));
		}

		@Override
		public ConfigurationTask.Type type() {
			return TYPE;
		}
	}
}
