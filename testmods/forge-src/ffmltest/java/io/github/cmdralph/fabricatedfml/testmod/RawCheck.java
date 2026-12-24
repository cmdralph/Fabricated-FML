package io.github.cmdralph.fabricatedfml.testmod;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.event.EventNetworkChannel;
import org.apache.commons.lang3.tuple.Pair;

/** A channel whose payloads come as events: the client sends a number, the server another one back. */
final class RawCheck {
	static final int ASKED = 21;
	static final int ANSWERED = 42;
	private static final ResourceLocation NAME = FfmlTest.id("raw");

	static final EventNetworkChannel CHANNEL = NetworkRegistry.newEventChannel(NAME, () -> Net.VERSION,
			Net.VERSION::equals, Net.VERSION::equals);

	private static volatile int answer; // the client's

	private RawCheck() {
	}

	static void register() {
		CHANNEL.addListener((NetworkEvent.ClientCustomPayloadEvent event) -> asked(event));
		CHANNEL.addListener((NetworkEvent.ServerCustomPayloadEvent event) -> answered(event));
	}

	static Packet<?> packet(NetworkDirection direction, int number) {
		FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
		buffer.writeInt(number);
		return direction.<Packet<?>>buildPacket(Pair.of(buffer, 0), NAME).getThis();
	}

	/** The number the client has had since it last asked, or 0. */
	static int answer() {
		return answer;
	}

	static void forget() {
		answer = 0;
	}

	private static void asked(NetworkEvent.ClientCustomPayloadEvent event) {
		NetworkEvent.Context context = event.getSource().get();
		context.setPacketHandled(true);
		int number = event.getPayload().readInt();
		ServerPlayer player = context.getSender();
		Checks.report("eventchannel", "SERVER", number != ASKED ? "the payload carries " + number
				: player == null || context.getDirection() != NetworkDirection.PLAY_TO_SERVER
						? "it came from " + player + " as " + context.getDirection() : null);
		if (player != null) {
			context.enqueueWork(() -> player.connection.send(packet(NetworkDirection.PLAY_TO_CLIENT, ANSWERED)));
		}
	}

	private static void answered(NetworkEvent.ServerCustomPayloadEvent event) {
		event.getSource().get().setPacketHandled(true);
		answer = event.getPayload().readInt();
	}
}
