package io.github.cmdralph.fabricatedfml.testmod;

import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

/** The server's half of what {@link NetworkClient} asks of it over the SimpleChannel. */
final class PayloadCheck {
	private PayloadCheck() {
	}

	/** Comes on the network's thread, and goes on in the server's. */
	static void ping(Net.Ping ping, Supplier<NetworkEvent.Context> source) {
		NetworkEvent.Context context = source.get();
		context.setPacketHandled(true);
		ServerPlayer player = context.getSender();
		if (player == null || context.getDirection() != NetworkDirection.PLAY_TO_SERVER) {
			Checks.report("payload", "SERVER", "the ping came from " + player + " as " + context.getDirection());
			return;
		}
		context.enqueueWork(() -> answer(ping.number(), player, context));
	}

	private static void answer(int number, ServerPlayer player, NetworkEvent.Context context) {
		ServerLevel level = player.serverLevel();
		Checks.report("payload", level, number != 1 ? "the ping carries " + number
				: level.getServer().isSameThread() ? null : "the work was not run on the server's thread");
		Checks.run("channel", level, () -> Net.ASKED_ON_SERVER.contains(Net.VERSION)
				&& Net.CHANNEL.isRemotePresent(player.connection.connection) ? null
				: "the server was asked about the client's versions " + Net.ASKED_ON_SERVER
						+ " and says the client has the channel: " + Net.CHANNEL.isRemotePresent(player.connection.connection));
		Net.CHANNEL.reply(new Net.Pong(2), context);
		Net.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Net.Notice("player"));
		Net.CHANNEL.send(PacketDistributor.ALL.noArg(), new Net.Notice("all"));
		Net.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), new Net.Notice("tracking"));
		Net.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Net.Large(Net.pattern()));
	}

	static void wished(Net.Request request, Supplier<NetworkEvent.Context> source) {
		ServerPlayer player = source.get().getSender();
		switch (request.wish()) {
			case MENU_WITH_NUMBER -> MenuCheck.open(player, false);
			case MENU_AT_PLACE -> MenuCheck.open(player, true);
			case SPAWN -> Carrier.spawn(player);
			case DISCARD -> Carrier.discardAll(player.serverLevel());
		}
	}
}
