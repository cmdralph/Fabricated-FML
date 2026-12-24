package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import io.netty.util.AttributeKey;
import net.minecraft.network.Connection;
import net.minecraftforge.network.NetworkHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A Fabric mod's fake player is put in the player list on a connection that never said hello, at times one without a
 * channel. Forge asks about it as the player joins, which would fail and keep the player out. Nothing is known of such a
 * connection, and nothing is kept from it.
 */
@Mixin(value = NetworkHooks.class, remap = false)
abstract class NetworkHooksMixin {
	/** By Forge's name for it, which only Forge's own package can reach. */
	@Unique
	private static final AttributeKey<String> FFML$NET_VERSION = AttributeKey.valueOf("fml:netversion");

	@Inject(method = "sendMCRegistryPackets", at = @At("HEAD"), cancellable = true)
	private static void ffml$noChannelToSendOn(Connection manager, String direction, CallbackInfo info) {
		if (manager.channel() == null) info.cancel();
	}

	@Inject(method = "isVanillaConnection", at = @At("HEAD"), cancellable = true)
	private static void ffml$nothingToFilter(Connection manager, CallbackInfoReturnable<Boolean> info) {
		if (manager != null && (manager.channel() == null || manager.channel().attr(FFML$NET_VERSION).get() == null)) {
			info.setReturnValue(false);
		}
	}

	@Inject(method = {"getConnectionData", "getChannelList"}, at = @At("HEAD"), cancellable = true)
	private static void ffml$nothingKnown(Connection manager, CallbackInfoReturnable<Object> info) {
		if (manager.channel() == null) info.setReturnValue(null);
	}
}
