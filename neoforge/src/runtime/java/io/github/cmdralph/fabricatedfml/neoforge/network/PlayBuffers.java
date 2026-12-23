package io.github.cmdralph.fabricatedfml.neoforge.network;

import java.util.function.Function;

import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.impl.networking.FabricRegistryFriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;

/**
 * The buffers a server writes to a player's connection. Fabric API notes on the game's which channels the client has;
 * NeoForge has the game make them with the kind of the connection, where its mods put buffers of their own.
 */
public final class PlayBuffers {
	private PlayBuffers() {
	}

	/** Makes NeoForge's buffers, with what Fabric API notes on the game's. */
	public static Function<ByteBuf, RegistryFriendlyByteBuf> joined(Function<ByteBuf, RegistryFriendlyByteBuf> game,
			Function<ByteBuf, RegistryFriendlyByteBuf> neoforge) {
		return buffer -> {
			RegistryFriendlyByteBuf made = neoforge.apply(buffer);
			((FabricRegistryFriendlyByteBuf) made).fabric_setSendableConfigurationChannels(
					((FabricRegistryFriendlyByteBuf) game.apply(buffer)).fabric_getSendableConfigurationChannels());
			return made;
		};
	}
}
