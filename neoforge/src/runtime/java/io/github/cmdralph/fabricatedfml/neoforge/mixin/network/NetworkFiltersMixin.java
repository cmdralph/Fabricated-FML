package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelPipeline;
import net.neoforged.neoforge.network.filters.NetworkFilters;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * NeoForge puts its filters right in front of the encoder. Fabric API's splitter stands there too, and what it makes of a
 * large payload only the encoder can write, so NeoForge's, which write each packet to measure it, have to come before it.
 */
@Mixin(value = NetworkFilters.class, remap = false)
abstract class NetworkFiltersMixin {
	@Unique
	private static final String FABRIC_SPLITTER = "fabric:splitter";

	@Redirect(method = "lambda$injectIfNecessary$0", at = @At(value = "INVOKE",
			target = "Lio/netty/channel/ChannelPipeline;addAfter(Ljava/lang/String;Ljava/lang/String;Lio/netty/channel/ChannelHandler;)Lio/netty/channel/ChannelPipeline;"))
	private static ChannelPipeline ffml$beforeFabrics(ChannelPipeline pipeline, String encoder, String name, ChannelHandler filter) {
		return pipeline.addAfter(pipeline.get(FABRIC_SPLITTER) == null ? encoder : FABRIC_SPLITTER, name, filter);
	}
}
