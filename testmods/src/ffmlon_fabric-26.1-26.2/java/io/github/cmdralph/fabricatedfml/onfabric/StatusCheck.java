package io.github.cmdralph.fabricatedfml.onfabric;

import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.status.ClientboundStatusResponsePacket;
import net.minecraft.network.protocol.status.ServerStatus;
import net.minecraft.network.protocol.status.ServerboundStatusRequestPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerStatusPacketListenerImpl;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A Fabric mod may change the status that a listener is given, which is then what the listener has to send, although
 * NeoForge encoded an answer before. Later versions of NeoForge keep none.
 */
@EventBusSubscriber(modid = OnFabric.ID)
public final class StatusCheck {
	private static final Logger LOGGER = LoggerFactory.getLogger(OnFabric.ID);
	private static final String OTHER_MOTD = "a message of the day of a Fabric mod";
	private static boolean done;

	private StatusCheck() {
	}

	/** At the first tick, as the server has its status only then. */
	@SubscribeEvent
	public static void check(ServerTickEvent.Post event) {
		if (done) return;
		done = true;
		String problem = answer(event.getServer());
		if (problem == null) LOGGER.info("[{}] PASS status-answer", OnFabric.ID);
		else LOGGER.error("[{}] FAIL status-answer: {}", OnFabric.ID, problem);
	}

	private static String answer(MinecraftServer server) {
		ServerStatus status = server.getStatus();
		if (server.getStatusJson() == null) return "NeoForge has encoded no answer that it could send in place of the status";
		ServerStatus changed = new ServerStatus(Component.literal(OTHER_MOTD), status.players(), status.version(), status.favicon(),
				status.enforcesSecureChat(), status.isModded());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		EmbeddedChannel channel = new EmbeddedChannel(connection);
		new ServerStatusPacketListenerImpl(changed, connection, server.getStatusJson())
				.handleStatusRequest(ServerboundStatusRequestPacket.INSTANCE);
		Object packet = channel.readOutbound();
		channel.close();
		if (!(packet instanceof ClientboundStatusResponsePacket answer)) return "the answer is " + packet;
		FriendlyByteBuf data = new FriendlyByteBuf(Unpooled.buffer());
		ClientboundStatusResponsePacket.STREAM_CODEC.encode(data, answer);
		String json = data.readUtf();
		return json.contains(OTHER_MOTD) ? null : "the server answers " + json;
	}
}
