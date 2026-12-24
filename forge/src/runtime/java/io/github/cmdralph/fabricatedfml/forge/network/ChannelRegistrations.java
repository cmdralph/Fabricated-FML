package io.github.cmdralph.fabricatedfml.forge.network;

import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.ICustomPacket;
import net.minecraftforge.network.NetworkHooks;

/**
 * The two payloads by which a side says what channels it hears. Fabric API takes them for itself before the game's
 * method, where Forge's hook for payloads is, so Forge is told of them first.
 */
public final class ChannelRegistrations {
	private static final ResourceLocation REGISTER = new ResourceLocation("minecraft", "register");
	private static final ResourceLocation UNREGISTER = new ResourceLocation("minecraft", "unregister");

	private ChannelRegistrations() {
	}

	public static void tellForge(ResourceLocation channel, ICustomPacket<?> packet, Connection connection) {
		if (!channel.equals(REGISTER) && !channel.equals(UNREGISTER)) return;
		// A client's payload is read where it lies, and Fabric API reads it after Forge.
		FriendlyByteBuf data = packet.getInternalData();
		int start = data.readerIndex();
		NetworkHooks.onCustomPayload(packet, connection);
		data.readerIndex(start);
	}
}
