package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import io.github.cmdralph.fabricatedfml.neoforge.network.FabricPayloads;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A client's payload for a NeoForge mod while it plays. The game's method is left to drop all others. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerPayloadMixin {
	@Inject(method = "handleCustomPayload", at = @At("HEAD"), cancellable = true)
	private void ffml$modPayload(ServerboundCustomPayloadPacket packet, CallbackInfo info) {
		if (!FabricPayloads.isNeoForges(packet.payload())) return;
		NetworkRegistry.handleModdedPayload((ServerGamePacketListenerImpl) (Object) this, packet);
		info.cancel();
	}
}
