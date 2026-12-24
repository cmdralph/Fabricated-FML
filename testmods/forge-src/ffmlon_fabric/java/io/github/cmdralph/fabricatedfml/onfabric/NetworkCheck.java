package io.github.cmdralph.fabricatedfml.onfabric;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.AttributeKey;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.network.protocol.status.ClientboundStatusResponsePacket;
import net.minecraft.network.protocol.status.ServerStatus;
import net.minecraft.network.protocol.status.ServerboundStatusRequestPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerStatusPacketListenerImpl;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import net.minecraftforge.server.command.TextComponentHelper;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a server does for Fabric's mods, their fake players, proxies and clients, none of which Forge has or does this way.
 * Fabric API is named by reflection only, as the test mods are built without it.
 */
final class NetworkCheck {
	private static final Logger LOGGER = LoggerFactory.getLogger(OnFabric.ID);
	private static final String ONE = OnFabric.ID + ":one";
	private static final String TWO = OnFabric.ID + ":two";
	private static final String THREE = OnFabric.ID + ":three";
	private static final String OTHER_MOTD = "a message of the day of a Fabric mod";

	private static final DeferredRegister<Potion> POTIONS = DeferredRegister.create(ForgeRegistries.POTIONS, OnFabric.ID);
	private static final RegistryObject<Potion> TONIC = POTIONS.register("tonic", () -> new Potion());
	/** Under a Fabric mod's name, and by name not in the order in which they are registered. */
	private static final DeferredRegister<Potion> FABRIC_POTIONS = DeferredRegister.create(ForgeRegistries.POTIONS, "fabric-api");
	private static final List<RegistryObject<Potion>> OF_A_FABRIC_MOD = Stream.of("first", "second", "third")
			.map(name -> FABRIC_POTIONS.register(name, () -> new Potion())).toList();
	/** How often Forge told the channel of this mod's that the other side says what it hears. */
	private static final AtomicInteger TOLD = new AtomicInteger();

	private NetworkCheck() {
	}

	static void register(IEventBus modBus) {
		// Before the other, so that they have to be moved behind it.
		FABRIC_POTIONS.register(modBus);
		POTIONS.register(modBus);
		NetworkRegistry.newEventChannel(ResourceLocation.fromNamespaceAndPath(OnFabric.ID, "told"), () -> "1", any -> true, any -> true)
				.addListener((NetworkEvent.ChannelRegistrationChangeEvent event) -> TOLD.incrementAndGet());
	}

	/** On the server's thread, once it has its status. */
	static void check(MinecraftServer server) {
		run("fake-player", () -> fakePlayer(server));
		run("placed-player", () -> placedPlayers(server));
		run("heard-channels", NetworkCheck::heardChannels);
		run("status-answer", () -> statusAnswer(server));
		run("host-name", NetworkCheck::hostName);
		run("potion-numbers", () -> potionNumbers(server));
	}

	private interface Work {
		@Nullable String problem() throws ReflectiveOperationException;
	}

	private static void run(String check, Work work) {
		String problem;
		try {
			problem = work.problem();
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			LOGGER.error("[{}] {} ended early", OnFabric.ID, check, e);
			problem = "it ended with " + e;
		}
		OnFabric.report(check, problem);
	}

	/** Fabric API keeps what it tells its mods of until the player leaves, which a fake player of Forge's never does. */
	private static @Nullable String fakePlayer(MinecraftServer server) throws ReflectiveOperationException {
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
		ServerGamePacketListenerImpl other = new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND),
				new ServerPlayer(server, level, profile("other")));
		if (!told.contains(other)) return "Fabric API didn't tell of a player's listener";
		if (told.contains(fake.connection)) return "Fabric API told its mods of a fake player, which it then keeps for ever";
		Class<?> untracked = Class.forName("net.fabricmc.fabric.impl.networking.UntrackedNetworkHandler");
		return untracked.isInstance(fake.connection) ? null : "Fabric API tracks the networking of a fake player";
	}

	/** As a Fabric mod puts a fake player of its own in the player list: on a connection that never said hello. */
	private static @Nullable String placedPlayers(MinecraftServer server) {
		for (boolean channelled : new boolean[] {true, false}) {
			String how = channelled ? "on a channel that never said hello" : "on a connection without a channel";
			Connection connection = new Connection(PacketFlow.SERVERBOUND);
			EmbeddedChannel channel = channelled ? new EmbeddedChannel(connection) : null;
			ServerPlayer player = new ServerPlayer(server, server.overworld(), profile(channelled ? "embedded" : "bare"));
			try {
				server.getPlayerList().placeNewPlayer(connection, player);
				// Forge's helper for a mod's message, which asks what kind the other side is.
				TextComponentHelper.createComponentTranslation(player, "chat.type.announcement", "server", "checked");
			} catch (RuntimeException e) {
				LOGGER.error("[{}] placing or writing to a player {} failed", OnFabric.ID, how, e);
				return "placing or writing to a player " + how + " ended with " + e;
			}
			if (!server.getPlayerList().getPlayers().contains(player)) return "a player " + how + " did not join";
			player.connection.onDisconnect(Component.literal("checked"));
			if (channel != null) channel.close();
		}
		return null;
	}

	/** A Fabric peer names its channels, which this side must not name back as its own. */
	private static @Nullable String heardChannels() {
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		EmbeddedChannel channel = new EmbeddedChannel(connection);
		// As Fabric writes it: a NUL between names, none after the last.
		hear(connection, "register", ONE + "\0" + TWO);
		NetworkHooks.sendMCRegistryPackets(connection, "PLAY_TO_CLIENT");
		Set<String> sent = sent(channel);
		if (!sent.contains("fml:play") || sent.contains(ONE) || sent.contains(TWO)) return "what is sent as heard here is " + sent;
		if (!remote(connection).equals(Set.of(ONE, TWO))) return "after a register the other side hears " + remote(connection);
		hear(connection, "unregister", ONE);
		hear(connection, "register", THREE);
		Set<String> heard = remote(connection);
		if (!heard.equals(Set.of(TWO, THREE))) return "after an unregister and a register the other side hears " + heard;
		// A client may name channels without end, so a packet has to cost what it names and not what was named before.
		Set<ResourceLocation> before = NetworkHooks.getChannelList(connection).getRemoteLocations();
		int told = TOLD.get();
		hear(connection, "register", OnFabric.ID + ":told");
		hear(connection, "register", ONE);
		channel.close();
		if (TOLD.get() != told + 1) return "Forge's channel was told " + (TOLD.get() - told) + " times of one register that named it";
		return before.contains(ResourceLocation.tryParse(ONE)) ? null : "the names heard were copied for a register";
	}

	private static void hear(Connection connection, String what, String names) {
		FriendlyByteBuf data = new FriendlyByteBuf(Unpooled.wrappedBuffer(names.getBytes(StandardCharsets.UTF_8)));
		NetworkHooks.onCustomPayload(new ServerboundCustomPayloadPacket(ResourceLocation.fromNamespaceAndPath("minecraft", what), data),
				connection);
	}

	private static Set<String> sent(EmbeddedChannel channel) {
		Set<String> names = new HashSet<>();
		for (Object packet = channel.readOutbound(); packet != null; packet = channel.readOutbound()) {
			if (packet instanceof ClientboundCustomPayloadPacket payload && payload.getIdentifier().toString().equals("minecraft:register")) {
				names.addAll(List.of(payload.getData().toString(StandardCharsets.UTF_8).split("\0")));
			}
		}
		return names;
	}

	private static Set<String> remote(Connection connection) {
		return NetworkHooks.getChannelList(connection).getRemoteLocations().stream().map(ResourceLocation::toString).collect(Collectors.toSet());
	}

	/** A Fabric mod may change the status that a listener is given, which is then what the listener has to send. */
	private static @Nullable String statusAnswer(MinecraftServer server) {
		ServerStatus status = server.getStatus();
		if (server.getStatusJson() == null) return "Forge has encoded no answer that it could send in place of the status";
		ServerStatus changed = new ServerStatus(Component.literal(OTHER_MOTD), status.players(), status.version(), status.favicon(),
				status.enforcesSecureChat(), status.forgeData());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		EmbeddedChannel channel = new EmbeddedChannel(connection);
		new ServerStatusPacketListenerImpl(changed, connection, server.getStatusJson()).handleStatusRequest(new ServerboundStatusRequestPacket());
		Object packet = channel.readOutbound();
		channel.close();
		if (!(packet instanceof ClientboundStatusResponsePacket answer)) return "the answer is " + packet;
		FriendlyByteBuf data = new FriendlyByteBuf(Unpooled.buffer());
		answer.write(data);
		String json = data.readUtf();
		return json.contains(OTHER_MOTD) && json.contains("\"forgeData\"") ? null : "the server answers " + json;
	}

	/** A proxy writes who the player is behind the host name, where a Fabric mod reads it. Forge's own mark comes out. */
	private static @Nullable String hostName() {
		String forwarded = "localhost\0" + "127.0.0.1\0" + "0123456789abcdef0123456789abcdef\0" + "[]";
		String proxied = intention(forwarded).getHostName();
		if (!proxied.equals(forwarded)) return "a name that a proxy sent reads " + proxied.replace('\0', '|');
		ClientIntentionPacket forge = intention("localhost\0FML3\0");
		return forge.getHostName().equals("localhost") && forge.getFMLVersion().equals("FML3") ? null
				: "a Forge client's name reads " + forge.getHostName().replace('\0', '|') + " with " + forge.getFMLVersion();
	}

	private static ClientIntentionPacket intention(String hostName) {
		FriendlyByteBuf data = new FriendlyByteBuf(Unpooled.buffer());
		data.writeVarInt(0);
		data.writeUtf(hostName);
		data.writeShort(25565);
		// To log in.
		data.writeVarInt(2);
		return new ClientIntentionPacket(data);
	}

	/**
	 * Forge's mods send potions by number, so Fabric API has to sync the numbers where a mod adds one. A client with Forge
	 * need not have a Fabric mod's potion, which it isn't sent, and has to number it as the server does.
	 */
	private static @Nullable String potionNumbers(MinecraftServer server) throws ReflectiveOperationException {
		ResourceLocation registry = Registries.POTION.location();
		Object sent = registriesSent(server, "FML3").get(registry);
		if (!(sent instanceof Map<?, ?> potions) || !potions.containsKey(TONIC.getId())) {
			return "a client with Forge is sent no number of the potion of a Forge mod: " + sent;
		}
		for (RegistryObject<Potion> potion : OF_A_FABRIC_MOD) {
			if (potions.containsKey(potion.getId())) return "a client with Forge is sent " + potion.getId() + ", a Fabric mod's";
		}
		if (registriesSent(server, "NONE").containsKey(registry)) return "a client without Forge is sent potions";
		// What Fabric API's client does with what it is sent, done to the server's own registry: no number may change.
		Registry<Potion> games = server.registryAccess().registryOrThrow(Registries.POTION);
		Map<ResourceLocation, Integer> numbers = numbersIn(games);
		Class<?> mode = Class.forName("net.fabricmc.fabric.impl.registry.sync.RemappableRegistry$RemapMode");
		Class.forName("net.fabricmc.fabric.impl.registry.sync.RegistrySyncManager").getMethod("apply", Map.class, mode)
				.invoke(null, Map.of(registry, potions), mode.getField("REMOTE").get(null));
		List<String> changed = numbersIn(games).entrySet().stream()
				.filter(entry -> !entry.getValue().equals(numbers.get(entry.getKey())))
				.map(entry -> entry.getKey() + " " + numbers.get(entry.getKey()) + " as " + entry.getValue()).toList();
		return changed.isEmpty() ? null : "a client with Forge numbers otherwise: " + changed;
	}

	private static <T> Map<ResourceLocation, Integer> numbersIn(Registry<T> registry) {
		return registry.keySet().stream().collect(Collectors.toMap(id -> id, id -> registry.getId(registry.get(id))));
	}

	/** The registries that Fabric API sends a client that said this version of FML's as it connected. */
	private static Map<?, ?> registriesSent(MinecraftServer server, String version) throws ReflectiveOperationException {
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		EmbeddedChannel channel = new EmbeddedChannel(connection);
		channel.attr(AttributeKey.<String>valueOf("fml:netversion")).set(version);
		ServerPlayer player = new ServerPlayer(server, server.overworld(), profile("synced-" + version));
		new ServerGamePacketListenerImpl(server, connection, player);
		Class.forName("net.fabricmc.fabric.impl.registry.sync.RegistrySyncManager")
				.getMethod("sendPacket", MinecraftServer.class, ServerPlayer.class).invoke(null, server, player);
		Class<?> handlers = Class.forName("net.fabricmc.fabric.impl.registry.sync.packet.DirectRegistryPacketHandler");
		Object handler = handlers.getConstructor().newInstance();
		Object id = handlers.getMethod("getPacketId").invoke(handler);
		boolean any = false;
		for (Object packet = channel.readOutbound(); packet != null; packet = channel.readOutbound()) {
			if (packet instanceof ClientboundCustomPayloadPacket payload && payload.getIdentifier().equals(id)) {
				handlers.getMethod("receivePacket", FriendlyByteBuf.class).invoke(handler, payload.getData());
				any = true;
			}
		}
		channel.close();
		return any ? (Map<?, ?>) handlers.getMethod("getSyncedRegistryMap").invoke(handler) : Map.of();
	}

	private static GameProfile profile(String name) {
		String id = "ffml-" + name;
		return new GameProfile(UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)), id);
	}
}
