package io.github.cmdralph.fabricatedfml.neoforge.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerCommonPacketListener;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * NeoForge's payloads beside Fabric mods'. The game's codecs are those of Fabric API, which gets every payload of
 * NeoForge's, and NeoForge keeps its hands off all others. It extends the registry to read what that has collected.
 */
public final class FabricPayloads extends NetworkRegistry {
	private FabricPayloads() {
	}

	/**
	 * Gives Fabric API the codecs of NeoForge and its mods, once they are all there.
	 *
	 * @throws IllegalArgumentException where a Fabric mod has registered a payload of the same name
	 */
	public static void addToFabric() {
		PAYLOAD_REGISTRATIONS.forEach((protocol, registrations) -> registrations.values().forEach(registration -> {
			for (PacketFlow flow : PacketFlow.values()) {
				if (registration.matchesFlow(flow)) add(registry(protocol, flow), registration.type(), registration.codec());
			}
		}));
		// NeoForge's own payloads for the handshake are in no registration. Fabric API has the others of this list.
		for (Identifier id : BUILTIN_PAYLOADS.keySet()) {
			if (!id.getNamespace().equals("neoforge")) continue;
			for (PacketFlow flow : PacketFlow.values()) {
				StreamCodec<?, ?> codec = getCodec(id, ConnectionProtocol.CONFIGURATION, flow);
				if (codec != null) add(registry(ConnectionProtocol.CONFIGURATION, flow), new CustomPacketPayload.Type<>(id), codec);
			}
		}
	}

	private static PayloadTypeRegistry<?> registry(ConnectionProtocol protocol, PacketFlow flow) {
		boolean toClient = flow == PacketFlow.CLIENTBOUND;
		if (protocol == ConnectionProtocol.CONFIGURATION) {
			return toClient ? PayloadTypeRegistry.clientboundConfiguration() : PayloadTypeRegistry.serverboundConfiguration();
		}
		return toClient ? PayloadTypeRegistry.clientboundPlay() : PayloadTypeRegistry.serverboundPlay();
	}

	/** The registries differ in the buffer they read from, which NeoForge has checked against the codec. */
	@SuppressWarnings({"unchecked", "rawtypes"})
	private static void add(PayloadTypeRegistry registry, CustomPacketPayload.Type type, StreamCodec codec) {
		registry.register(type, codec);
	}

	/**
	 * Whether NeoForge or one of its mods registered the payload. A payload that nothing could read carries its name
	 * without being of its kind.
	 */
	public static boolean isNeoForges(CustomPacketPayload payload) {
		if (payload instanceof DiscardedPayload) return false;
		Identifier id = payload.type().id();
		return PAYLOAD_REGISTRATIONS.get(ConnectionProtocol.PLAY).containsKey(id)
				|| PAYLOAD_REGISTRATIONS.get(ConnectionProtocol.CONFIGURATION).containsKey(id);
	}

	/** NeoForge refuses to send a payload that has no channel; a Fabric mod's payload never has one. */
	public static void checkNeoForgesPacket(Packet<?> packet, ServerCommonPacketListener listener) {
		if (packet instanceof ClientboundCustomPayloadPacket custom && !isNeoForges(custom.payload())) return;
		NetworkRegistry.checkPacket(packet, listener);
	}

	/** The same on the client. */
	public static void checkNeoForgesPacket(Packet<?> packet, ClientCommonPacketListener listener) {
		if (packet instanceof ServerboundCustomPayloadPacket custom && !isNeoForges(custom.payload())) return;
		NetworkRegistry.checkPacket(packet, listener);
	}
}
