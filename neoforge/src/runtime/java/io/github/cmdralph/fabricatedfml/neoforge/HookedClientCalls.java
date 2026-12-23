package io.github.cmdralph.fabricatedfml.neoforge;

import net.minecraft.network.protocol.configuration.ClientConfigurationPacketListener;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.PackRepository;

/** The calls of {@link HookedCalls} that only a client makes. */
public final class HookedClientCalls {
	private HookedClientCalls() {
	}

	/** {@link ClientLifecycle#finish} calls NeoForge's, once Fabric's mods have registered too. */
	public static void finish() {
	}

	public static void addModPackFinders(PackRepository repository) {
		HookedCalls.addModPackFinders(repository, PackType.CLIENT_RESOURCES, false);
	}

	/** Without NeoForge's handshake it would disconnect as soon as a mod requires a payload. */
	public static void initializeOtherConnection(ClientConfigurationPacketListener listener) {
	}
}
