package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ServerboundCustomQueryPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraftforge.fml.util.thread.SidedThreadGroups;
import net.minecraftforge.network.NetworkHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Forge's negotiation at login: before the game lets a player in, and before Fabric API asks its own questions, which it
 * does where the game would let the player in. Forge does it in a state of the login of its own, which its changes to
 * four methods enter and leave. Those methods stay the game's (hooks.rules), so that all of it is here or none of it.
 * Only Forge's replies come while it lasts, and Fabric API, which would call each of them unknown, doesn't see them.
 * The state itself is not needed here, and has no name that code outside the listener could use.
 */
@Mixin(ServerLoginPacketListenerImpl.class)
abstract class LoginNegotiationMixin {
	@Shadow
	@Final
	Connection connection;
	@Shadow
	private ServerPlayer delayedAcceptPlayer;

	@Unique
	private boolean ffml$negotiated;
	/** Read where replies arrive, on the connection's thread. */
	@Unique
	private volatile boolean ffml$negotiating;

	@Shadow
	public abstract void disconnect(Component reason);

	@WrapOperation(method = "tick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/network/ServerLoginPacketListenerImpl;handleAcceptedLogin()V"))
	private void ffml$negotiateFirst(ServerLoginPacketListenerImpl listener, Operation<Void> accept) {
		if (!ffml$negotiated) {
			ffml$negotiating = true;
			// One step a tick, as long as the game's limit on a slow login allows.
			if (!NetworkHooks.tickNegotiation(listener, connection, delayedAcceptPlayer)) return;
			ffml$negotiating = false;
			ffml$negotiated = true;
		}
		accept.call(listener);
	}

	/**
	 * Forge tells by a thread's group on which side code runs. The thread the game made for asking who the player is
	 * becomes the task of one in the server's group, with its name and its handler.
	 */
	@WrapOperation(method = "handleKey", at = @At(value = "INVOKE", target = "Ljava/lang/Thread;start()V", remap = false))
	private void ffml$onTheServersSide(Thread authenticator, Operation<Void> start) {
		Thread sided = SidedThreadGroups.SERVER.newThread(authenticator);
		sided.setName(authenticator.getName());
		sided.setUncaughtExceptionHandler(authenticator.getUncaughtExceptionHandler());
		start.call(sided);
	}

	@WrapMethod(method = "handleCustomQueryPacket")
	private void ffml$forgesReply(ServerboundCustomQueryPacket packet, Operation<Void> others) {
		if (!ffml$negotiating) {
			others.call(packet);
		} else if (!NetworkHooks.onCustomPayload(packet, connection)) {
			disconnect(Component.translatable("multiplayer.disconnect.unexpected_query_response"));
		}
	}
}
