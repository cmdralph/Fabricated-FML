package io.github.cmdralph.fabricatedfml.neoforge.mixin.network.client;

import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.neoforged.neoforge.network.payload.MinecraftRegisterPayload;
import net.neoforged.neoforge.network.payload.MinecraftUnregisterPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The same as on the server: Fabric API says which channels are listened on. */
@Mixin(ClientCommonPacketListenerImpl.class)
abstract class ClientSendMixin {
	@Inject(method = "send(Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), cancellable = true)
	private void ffml$noChannelList(Packet<?> packet, CallbackInfo info) {
		if (packet instanceof ServerboundCustomPayloadPacket custom && (custom.payload() instanceof MinecraftRegisterPayload
				|| custom.payload() instanceof MinecraftUnregisterPayload)) {
			info.cancel();
		}
	}
}
