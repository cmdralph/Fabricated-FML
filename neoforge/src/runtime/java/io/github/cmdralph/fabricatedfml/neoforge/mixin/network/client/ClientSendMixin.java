package io.github.cmdralph.fabricatedfml.neoforge.mixin.network.client;

import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.neoforged.neoforge.network.payload.MinecraftRegisterPayload;
import net.neoforged.neoforge.network.payload.MinecraftUnregisterPayload;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The same as on the server: Fabric API says which channels are listened on. */
@Mixin(ClientCommonPacketListenerImpl.class)
abstract class ClientSendMixin {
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

	@Inject(method = "send(Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), cancellable = true)
	private void ffml$noChannelList(Packet<?> packet, CallbackInfo info) {
		if (packet instanceof ServerboundCustomPayloadPacket custom && (custom.payload() instanceof MinecraftRegisterPayload
				|| custom.payload() instanceof MinecraftUnregisterPayload)) {
			info.cancel();
		}
	}
}
