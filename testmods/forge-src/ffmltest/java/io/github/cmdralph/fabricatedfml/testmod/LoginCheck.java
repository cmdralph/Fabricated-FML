package io.github.cmdralph.fabricatedfml.testmod;

import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

/**
 * A message the server sends while the client logs in, which the client answers. The server does not let the player in
 * before the answer is there.
 */
public final class LoginCheck {
	private static final int NUMBER = 1234;

	private static volatile boolean heard; // the client's
	private static volatile @Nullable String wrong;

	/** The server's, which Forge makes with the constructor without arguments. */
	public static final class Hello implements IntSupplier {
		final int number;
		private int index;

		public Hello() {
			this(NUMBER);
		}

		Hello(int number) {
			this.number = number;
		}

		@Override
		public int getAsInt() {
			return index;
		}

		void index(int index) {
			this.index = index;
		}
	}

	public static final class Ack implements IntSupplier {
		final int number;
		private int index;

		Ack(int number) {
			this.number = number;
		}

		@Override
		public int getAsInt() {
			return index;
		}

		void index(int index) {
			this.index = index;
		}
	}

	private LoginCheck() {
	}

	/** On the client. */
	static void hello(Hello hello, Supplier<NetworkEvent.Context> source) {
		NetworkEvent.Context context = source.get();
		wrong = context.getDirection() != NetworkDirection.LOGIN_TO_CLIENT ? "it came as " + context.getDirection()
				: hello.number != NUMBER ? "it carries " + hello.number : null;
		heard = true;
		context.setPacketHandled(true);
		Net.CHANNEL.reply(new Ack(hello.number + 1), context);
	}

	/** On the server, before there is a player. */
	static void acked(Ack ack, Supplier<NetworkEvent.Context> source) {
		NetworkEvent.Context context = source.get();
		context.setPacketHandled(true);
		Checks.report("login", "SERVER", context.getDirection() != NetworkDirection.LOGIN_TO_SERVER
				? "the answer came as " + context.getDirection()
				: ack.number != NUMBER + 1 ? "the answer carries " + ack.number
				: context.getSender() == null ? null : "the answer came when the player was already in");
	}

	/** What the client found. */
	static @Nullable String onClient() {
		return heard ? wrong : "the server's message never came while the client logged in";
	}
}
