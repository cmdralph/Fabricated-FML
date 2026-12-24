package io.github.cmdralph.fabricatedfml.forge.mixin.network.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.cmdralph.fabricatedfml.forge.network.ChannelRegistrations;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Around the method, so that it runs before what Fabric API injects at its head. */
@Mixin(ClientPacketListener.class)
abstract class ClientRegisterChannelsMixin {
	@Shadow
	@Final
	private Connection connection;

	@WrapMethod(method = "handleCustomPayload")
	private void ffml$channels(ClientboundCustomPayloadPacket packet, Operation<Void> original) {
		ChannelRegistrations.tellForge(packet.getIdentifier(), packet, connection);
		original.call(packet);
	}
}
