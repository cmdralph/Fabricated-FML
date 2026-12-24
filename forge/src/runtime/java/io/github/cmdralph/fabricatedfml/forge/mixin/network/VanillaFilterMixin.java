package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import io.github.cmdralph.fabricatedfml.forge.network.OtherClients;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateTagsPacket;
import net.minecraftforge.network.filters.VanillaConnectionNetworkFilter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forge's filter for connections without Forge takes out of packets everything that isn't the game's. A client of
 * Fabric has to keep what its own mods add, so only what Forge and its mods bring is taken out.
 */
@Mixin(value = VanillaConnectionNetworkFilter.class, remap = false)
abstract class VanillaFilterMixin {
	@Inject(method = "filterEntityProperties", at = @At("HEAD"), cancellable = true)
	private static void ffml$attributes(ClientboundUpdateAttributesPacket packet,
			CallbackInfoReturnable<ClientboundUpdateAttributesPacket> info) {
		info.setReturnValue(OtherClients.attributes(packet));
	}

	/**
	 * The command tree is cleaned where it is made: the packet can't be read again here, where the registries that
	 * arguments of Fabric mods name are unknown.
	 */
	@Inject(method = "filterCommandList", at = @At("HEAD"), cancellable = true)
	private static void ffml$commands(ClientboundCommandsPacket packet, CallbackInfoReturnable<ClientboundCommandsPacket> info) {
		info.setReturnValue(packet);
	}

	@Inject(method = "filterCustomTagTypes", at = @At("HEAD"), cancellable = true)
	private static void ffml$tags(ClientboundUpdateTagsPacket packet, CallbackInfoReturnable<ClientboundUpdateTagsPacket> info) {
		info.setReturnValue(OtherClients.tags(packet));
	}
}
