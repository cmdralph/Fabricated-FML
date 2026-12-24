package io.github.cmdralph.fabricatedfml.testmod;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraftforge.network.HandshakeHandler;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * The mod's SimpleChannel and its messages. A message for the client is handled by a method of {@link NetworkClient},
 * which only a client loads: naming it here loads nothing on a server.
 */
final class Net {
	static final String VERSION = "1";
	/** More than the server takes from a client, so only sent to the client. */
	static final int LARGE = 900_000;

	/** The versions of the other side each side was asked about. */
	static final Set<String> ASKED_ON_CLIENT = ConcurrentHashMap.newKeySet();
	static final Set<String> ASKED_ON_SERVER = ConcurrentHashMap.newKeySet();

	static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(FfmlTest.id("main"), () -> VERSION,
			accepted(ASKED_ON_CLIENT), accepted(ASKED_ON_SERVER));

	/** The client sends 1. */
	record Ping(int number) {
	}

	/** The server's reply to it, 2. */
	record Pong(int number) {
	}

	/** Sent to the client in one of the ways of addressing, which it names. */
	record Notice(String way) {
	}

	record Large(byte[] data) {
	}

	/** Asks the server to do something only a server can. */
	record Request(Wish wish) {
	}

	enum Wish {
		MENU_WITH_NUMBER, MENU_AT_PLACE, SPAWN, DISCARD
	}

	private Net() {
	}

	static void register() {
		CHANNEL.messageBuilder(Ping.class, 0, NetworkDirection.PLAY_TO_SERVER)
				.encoder((ping, buffer) -> buffer.writeVarInt(ping.number()))
				.decoder(buffer -> new Ping(buffer.readVarInt()))
				.consumerNetworkThread(PayloadCheck::ping)
				.add();
		CHANNEL.messageBuilder(Pong.class, 1, NetworkDirection.PLAY_TO_CLIENT)
				.encoder((pong, buffer) -> buffer.writeVarInt(pong.number()))
				.decoder(buffer -> new Pong(buffer.readVarInt()))
				.consumerNetworkThread((Pong pong, Supplier<NetworkEvent.Context> source) -> NetworkClient.pong(pong, source))
				.add();
		CHANNEL.messageBuilder(Notice.class, 2, NetworkDirection.PLAY_TO_CLIENT)
				.encoder((notice, buffer) -> buffer.writeUtf(notice.way()))
				.decoder(buffer -> new Notice(buffer.readUtf()))
				.consumerMainThread((notice, source) -> NetworkClient.notice(notice))
				.add();
		CHANNEL.messageBuilder(Large.class, 3, NetworkDirection.PLAY_TO_CLIENT)
				.encoder((large, buffer) -> buffer.writeByteArray(large.data()))
				.decoder(buffer -> new Large(buffer.readByteArray(LARGE)))
				.consumerMainThread((large, source) -> NetworkClient.large(large))
				.add();
		CHANNEL.messageBuilder(Request.class, 4, NetworkDirection.PLAY_TO_SERVER)
				.encoder((request, buffer) -> buffer.writeEnum(request.wish()))
				.decoder(buffer -> new Request(buffer.readEnum(Wish.class)))
				.consumerMainThread(PayloadCheck::wished)
				.add();
		CHANNEL.messageBuilder(LoginCheck.Hello.class, 5, NetworkDirection.LOGIN_TO_CLIENT)
				.loginIndex(LoginCheck.Hello::getAsInt, LoginCheck.Hello::index)
				.encoder((hello, buffer) -> buffer.writeVarInt(hello.number))
				.decoder(buffer -> new LoginCheck.Hello(buffer.readVarInt()))
				.markAsLoginPacket()
				.consumerNetworkThread(LoginCheck::hello)
				.add();
		CHANNEL.messageBuilder(LoginCheck.Ack.class, 6, NetworkDirection.LOGIN_TO_SERVER)
				.loginIndex(LoginCheck.Ack::getAsInt, LoginCheck.Ack::index)
				.encoder((ack, buffer) -> buffer.writeVarInt(ack.number))
				.decoder(buffer -> new LoginCheck.Ack(buffer.readVarInt()))
				.consumerNetworkThread(HandshakeHandler.indexFirst((handshake, ack, source) -> LoginCheck.acked(ack, source)))
				.add();
	}

	static byte[] pattern() {
		byte[] data = new byte[LARGE];
		for (int i = 0; i < data.length; i++) {
			data[i] = (byte) (i % 251);
		}
		return data;
	}

	private static Predicate<String> accepted(Set<String> asked) {
		return version -> {
			asked.add(version);
			return VERSION.equals(version);
		};
	}
}
