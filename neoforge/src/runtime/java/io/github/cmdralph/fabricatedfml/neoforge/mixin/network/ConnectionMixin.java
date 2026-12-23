package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.UnconfiguredPipelineHandler;
import net.neoforged.neoforge.network.filters.NetworkFilters;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What NeoForge's handlers in the pipeline need from the connection, whether or not its changes are applied. */
@Mixin(Connection.class)
abstract class ConnectionMixin {
	/** Added by NeoForge. A payload that arrives in parts is read with it. */
	@Shadow
	@Nullable
	private ProtocolInfo<?> inboundProtocol;

	@Inject(method = "setupInboundProtocol", at = @At("HEAD"))
	private <T extends PacketListener> void ffml$inbound(ProtocolInfo<T> protocol, T listener, CallbackInfo info) {
		inboundProtocol = protocol;
	}

	/**
	 * The filters must see the packets of a bundle one by one, so they go back in front of the encoder once the
	 * unbundler is there.
	 */
	@ModifyArg(method = "setupOutboundProtocol", at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/network/UnconfiguredPipelineHandler$OutboundConfigurationTask;andThen(Lnet/minecraft/network/UnconfiguredPipelineHandler$OutboundConfigurationTask;)Lnet/minecraft/network/UnconfiguredPipelineHandler$OutboundConfigurationTask;"))
	private UnconfiguredPipelineHandler.OutboundConfigurationTask ffml$filters(
			UnconfiguredPipelineHandler.OutboundConfigurationTask unbundler) {
		Connection connection = (Connection) (Object) this;
		return unbundler.andThen(context -> NetworkFilters.injectIfNecessary(connection));
	}
}
