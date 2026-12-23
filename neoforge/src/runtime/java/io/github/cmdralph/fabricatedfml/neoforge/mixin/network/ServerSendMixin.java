package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.neoforged.neoforge.network.payload.MinecraftRegisterPayload;
import net.neoforged.neoforge.network.payload.MinecraftUnregisterPayload;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fabric API says which channels are listened on. NeoForge's messages of the same names are dropped: the codec for them
 * is Fabric API's, which can't write them.
 */
@Mixin(ServerCommonPacketListenerImpl.class)
abstract class ServerSendMixin {
	@Shadow
	@Final
	protected Connection connection;

	/**
	 * NeoForge adds this method, and Fabric API reads the same field through an accessor of the same name, which Mixin
	 * refuses to put over a method that no mixin wrote. Over one that a mixin wrote it leaves well alone. Not an
	 * {@code @Overwrite}: that would fail where the class doesn't get NeoForge's additions.
	 */
	public Connection getConnection() {
		return connection;
	}

	@Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",
			at = @At("HEAD"), cancellable = true)
	private void ffml$noChannelList(Packet<?> packet, ChannelFutureListener listener, CallbackInfo info) {
		if (packet instanceof ClientboundCustomPayloadPacket custom && (custom.payload() instanceof MinecraftRegisterPayload
				|| custom.payload() instanceof MinecraftUnregisterPayload)) {
			info.cancel();
		}
	}
}
