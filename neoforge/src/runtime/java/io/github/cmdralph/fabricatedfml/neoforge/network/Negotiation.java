package io.github.cmdralph.fabricatedfml.neoforge.network;

import java.util.Map;
import java.util.function.Consumer;

import io.github.cmdralph.fabricatedfml.neoforge.mixin.network.ServerConfigurationAccess;
import io.netty.util.AttributeKey;
import net.fabricmc.fabric.api.networking.v1.FabricServerConfigurationPacketListenerImpl;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.neoforge.network.ConfigurationInitialization;
import net.neoforged.neoforge.network.payload.ModdedNetworkQueryPayload;

/**
 * NeoForge's handshake with a client, beside Fabric's. NeoForge asks for the client's channels and waits for the answer
 * to a ping before it configures anything; here that is a task that Fabric API runs before all others.
 */
public final class Negotiation {
	private static final ConfigurationTask.Type TYPE = new ConfigurationTask.Type("fabricated-fml:neoforge_channels");
	/** On connections whose client has channels of Fabric API. */
	private static final AttributeKey<Boolean> FABRIC_CLIENT = AttributeKey.valueOf("fabricated-fml:fabric_client");

	private Negotiation() {
	}

	public static void register() {
		ServerConfigurationConnectionEvents.BEFORE_CONFIGURE.register((listener, server) -> {
			// Fabric API has the client's channels by now, and NeoForge puts its filter in on the answer to the task.
			if (!ServerConfigurationNetworking.getSendable(listener).isEmpty()) {
				listener.getConnection().channel().attr(FABRIC_CLIENT).set(true);
			}
			tasks(listener).addTask(new Query());
		});
		ServerConfigurationConnectionEvents.CONFIGURE.register((listener, server) ->
				ConfigurationInitialization.configureEarlyTasks(listener, tasks(listener)::addTask));
	}

	private static FabricServerConfigurationPacketListenerImpl tasks(ServerConfigurationPacketListenerImpl listener) {
		return (FabricServerConfigurationPacketListenerImpl) listener;
	}

	/** Whether the server has found that the other side of this connection uses Fabric API's networking. */
	public static boolean isFabricClient(Connection connection) {
		return connection.channel().hasAttr(FABRIC_CLIENT);
	}

	/**
	 * Takes the place of the call that configures a connection in NeoForge's answer to the pong. A client can send that
	 * pong at any time, so only the task that waits for it is finished.
	 */
	public static void negotiated(ServerConfigurationPacketListenerImpl listener) {
		ConfigurationTask task = ((ServerConfigurationAccess) listener).ffml$currentTask();
		if (task != null && task.type() == TYPE && listener.isAcceptingMessages()) tasks(listener).completeTask(TYPE);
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
