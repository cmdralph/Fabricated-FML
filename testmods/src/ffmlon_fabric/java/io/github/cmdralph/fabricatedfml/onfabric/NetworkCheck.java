package io.github.cmdralph.fabricatedfml.onfabric;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a server does for Fabric's mods and fake players, which NeoForge doesn't have. Fabric API is named by reflection
 * only, as the test mods are built without it.
 */
final class NetworkCheck {
	private static final Logger LOGGER = LoggerFactory.getLogger(OnFabric.ID);

	private NetworkCheck() {
	}

	static void check(MinecraftServer server) {
		try {
			OnFabric.report("fake-player", fakePlayer(server));
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			LOGGER.error("[{}] fake-player ended early", OnFabric.ID, e);
			OnFabric.report("fake-player", "it ended with " + e);
		}
	}

	/** Fabric API keeps what it tells its mods of until the player leaves, which a fake player of NeoForge's never does. */
	private static String fakePlayer(MinecraftServer server) throws ReflectiveOperationException {
		Set<Object> told = new HashSet<>();
		Class<?> events = Class.forName("net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents");
		Class<?> init = Class.forName("net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents$Init");
		Object listener = Proxy.newProxyInstance(init.getClassLoader(), new Class<?>[] {init}, (proxy, method, arguments) -> {
			if (method.getDeclaringClass() != Object.class) told.add(arguments[0]);
			return null;
		});
		Class.forName("net.fabricmc.fabric.api.event.Event").getMethod("register", Object.class)
				.invoke(events.getField("INIT").get(null), listener);

		ServerLevel level = server.overworld();
		FakePlayer fake = new FakePlayer(level, profile("fake"));
		// The listener of any other player, which shows that Fabric API tells of those it keeps.
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		EmbeddedChannel channel = new EmbeddedChannel(connection);
		GameProfile profile = profile("other");
		ServerGamePacketListenerImpl other = new ServerGamePacketListenerImpl(server, connection,
				new ServerPlayer(server, level, profile, ClientInformation.createDefault()), CommonListenerCookie.createInitial(profile, false));
		channel.close();
		if (!told.contains(other)) return "Fabric API didn't tell of a player's listener";
		if (told.contains(fake.connection)) return "Fabric API told its mods of a fake player, which it then keeps for ever";
		Class<?> untracked = Class.forName("net.fabricmc.fabric.impl.networking.UntrackedPacketListener");
		return untracked.isInstance(fake.connection) ? null : "Fabric API tracks the networking of a fake player";
	}

	private static GameProfile profile(String name) {
		String id = "ffml-" + name;
		return new GameProfile(UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)), id);
	}
}
