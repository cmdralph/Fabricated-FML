package io.github.cmdralph.fabricatedfml.neoforge.network;

import java.util.Set;
import java.util.function.Function;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.impl.networking.FabricRegistryFriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;

/**
 * The buffers a server writes to a player's connection. Fabric API notes on the game's which channels the client has;
 * NeoForge has the game make them with the kind of the connection, where its mods put buffers of their own.
 */
public final class PlayBuffers {
	private PlayBuffers() {
	}

	/**
	 * Makes NeoForge's buffers, with what Fabric API notes on the game's: the channels the client had when the configuration
	 * phase ended, which is now. One is made for each packet.
	 */
	public static Function<ByteBuf, RegistryFriendlyByteBuf> joined(Function<ByteBuf, RegistryFriendlyByteBuf> game,
			Function<ByteBuf, RegistryFriendlyByteBuf> neoforge) {
		Set<Identifier> channels = ((FabricRegistryFriendlyByteBuf) game.apply(Unpooled.EMPTY_BUFFER)).fabric_getSendableConfigurationChannels();
		return buffer -> {
			RegistryFriendlyByteBuf made = neoforge.apply(buffer);
			((FabricRegistryFriendlyByteBuf) made).fabric_setSendableConfigurationChannels(channels);
			return made;
		};
	}
}
