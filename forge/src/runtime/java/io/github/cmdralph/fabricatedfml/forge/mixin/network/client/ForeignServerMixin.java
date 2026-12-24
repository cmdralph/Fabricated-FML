package io.github.cmdralph.fabricatedfml.forge.mixin.network.client;

import java.util.function.Supplier;

import io.github.cmdralph.fabricatedfml.forge.network.FabricInstall;
import net.minecraft.network.chat.Component;
import net.minecraftforge.network.HandshakeHandler;
import net.minecraftforge.network.HandshakeMessages;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A server that speaks Forge's handshake without our channel is real Forge, which this client can't join. It is told
 * so at the server's list of mods, before anything of the server's is taken over.
 */
@Mixin(value = HandshakeHandler.class, remap = false)
abstract class ForeignServerMixin {
	@Inject(method = "handleServerModListOnClient", at = @At("HEAD"), cancellable = true)
	private void ffml$refuseRealForge(HandshakeMessages.S2CModList list, Supplier<NetworkEvent.Context> context, CallbackInfo info) {
		if (list.getChannels().containsKey(FabricInstall.CHANNEL)) return;
		context.get().setPacketHandled(true);
		context.get().getNetworkManager().disconnect(Component.literal("This server runs Forge. Joining a real Forge server is not "
				+ "supported: this game runs Forge mods on Fabric, and can join only servers that do the same, or servers "
				+ "without mods of Forge's."));
		info.cancel();
	}
}
