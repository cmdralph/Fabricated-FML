package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NeoForge's event for new tags, in the game's method that Fabric API needs kept. */
@Mixin(ClientPacketListener.class)
abstract class ClientTagsMixin {
	@Shadow
	@Final
	private RegistryAccess.Frozen registryAccess;

	@Inject(method = "handleUpdateTags",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/CreativeModeTabs;searchTab()Lnet/minecraft/world/item/CreativeModeTab;"))
	private void ffml$tagsUpdated(ClientboundUpdateTagsPacket packet, CallbackInfo ci) {
		boolean ownServer = ((ClientPacketListener) (Object) this).getConnection().isMemoryConnection();
		NeoForge.EVENT_BUS.post(new TagsUpdatedEvent.ClientPacketReceived(registryAccess, ownServer));
	}
}
