package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import java.util.Queue;
import java.util.function.Function;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.fml.ModLoader;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What NeoForge changes in the configuration phase besides its handshake, added to the game's methods, which Fabric API
 * builds on.
 */
@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class ServerConfigurationMixin extends ServerCommonPacketListenerImpl {
	@Shadow
	@Final
	private Queue<ConfigurationTask> configurationTasks;

	private ServerConfigurationMixin(MinecraftServer server, net.minecraft.network.Connection connection, CommonListenerCookie cookie) {
		super(server, connection, cookie);
	}

	@Inject(method = "addOptionalTasks", at = @At("TAIL"))
	private void ffml$modTasks(CallbackInfo info) {
		configurationTasks.addAll(ModLoader
				.postEventWithReturn(new RegisterConfigurationTasksEvent((ServerConfigurationPacketListenerImpl) (Object) this))
				.getConfigurationTasks());
	}

	/** NeoForge's codecs write more for a NeoForge client, which they know from the buffer. */
	@ModifyArg(method = "handleConfigurationFinished", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/network/protocol/SimpleUnboundProtocol;bind(Ljava/util/function/Function;)Lnet/minecraft/network/ProtocolInfo;"))
	private Function<ByteBuf, RegistryFriendlyByteBuf> ffml$connectionType(Function<ByteBuf, RegistryFriendlyByteBuf> buffers) {
		ConnectionType type = getConnectionType();
		return buffers.andThen(buffer -> {
			((RegistryBufferAccess) buffer).ffml$setConnectionType(type);
			return buffer;
		});
	}

	@Inject(method = "handleConfigurationFinished", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/network/Connection;setupOutboundProtocol(Lnet/minecraft/network/ProtocolInfo;)V"))
	private void ffml$finished(CallbackInfo info) {
		NetworkRegistry.onConfigurationFinished((ServerConfigurationPacketListenerImpl) (Object) this);
	}

	@WrapOperation(method = "handleConfigurationFinished", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/network/ServerConfigurationPacketListenerImpl;createCookie(Lnet/minecraft/server/level/ClientInformation;)Lnet/minecraft/server/network/CommonListenerCookie;"))
	private CommonListenerCookie ffml$cookie(ServerConfigurationPacketListenerImpl listener, ClientInformation information,
			Operation<CommonListenerCookie> original) {
		return createCookie(information, getConnectionType());
	}
}
