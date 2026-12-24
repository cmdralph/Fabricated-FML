package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import net.minecraft.network.Connection;
import net.minecraftforge.network.ConnectionType;
import net.minecraftforge.network.NetworkHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A Fabric mod's fake player is put in the player list on a connection that never said hello, at times one without a
 * channel. Forge asks about it as the player joins, which would fail and keep the player out, and as a mod writes the
 * player a message. Nothing is known of such a connection, and nothing is kept from it.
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

	/** Which all of Forge's questions about the other side's kind go through. */
	@Inject(method = "getConnectionType(Lio/netty/channel/Channel;)Lnet/minecraftforge/network/ConnectionType;",
			at = @At("HEAD"), cancellable = true)
	private static void ffml$neverSaidHello(Channel channel, CallbackInfoReturnable<ConnectionType> info) {
		if (channel == null || channel.attr(FFML$NET_VERSION).get() == null) info.setReturnValue(ConnectionType.MODDED);
	}

	/** Which throws by itself where there is no channel. */
	@Inject(method = "isVanillaConnection", at = @At("HEAD"), cancellable = true)
	private static void ffml$noChannel(Connection manager, CallbackInfoReturnable<Boolean> info) {
		if (manager != null && manager.channel() == null) info.setReturnValue(false);
	}

	@Inject(method = {"getConnectionData", "getChannelList"}, at = @At("HEAD"), cancellable = true)
	private static void ffml$nothingKnown(Connection manager, CallbackInfoReturnable<Object> info) {
		if (manager.channel() == null) info.setReturnValue(null);
	}
}
