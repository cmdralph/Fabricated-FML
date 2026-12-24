package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import net.minecraft.server.network.ServerStatusPacketListenerImpl;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * NeoForge before 26.3 sends the server list an answer that it encoded up to five seconds before, in place of the status it
 * was given, which a Fabric mod may change. Without that answer the status is encoded, as the game does. Not required:
 * later versions keep no answer.
 */
@Mixin(ServerStatusPacketListenerImpl.class)
abstract class StatusAnswerMixin {
	@ModifyArg(method = "handleStatusRequest", require = 0, index = 1, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/network/protocol/status/ClientboundStatusResponsePacket;<init>(Lnet/minecraft/network/protocol/status/ServerStatus;Ljava/lang/String;)V"))
	private @Nullable String ffml$encodeTheStatus(@Nullable String encodedBefore) {
		return null;
	}
}
