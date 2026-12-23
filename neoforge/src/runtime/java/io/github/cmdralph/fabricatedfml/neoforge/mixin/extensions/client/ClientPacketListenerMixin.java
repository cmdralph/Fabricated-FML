package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NeoForge's event for the player that takes the old one's place, in the game's method that Fabric API needs kept. */
@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
	@Inject(method = "handleRespawn",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;addEntity(Lnet/minecraft/world/entity/Entity;)V"))
	private void ffml$respawned(ClientboundRespawnPacket packet, CallbackInfo ci, @Local(name = "oldPlayer") LocalPlayer oldPlayer,
			@Local(name = "newPlayer") LocalPlayer newPlayer) {
		ClientHooks.firePlayerRespawn(Minecraft.getInstance().gameMode, oldPlayer, newPlayer, newPlayer.connection.getConnection());
	}
}
