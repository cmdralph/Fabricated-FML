package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import java.util.function.BooleanSupplier;

import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
	@Inject(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getNanos()J", ordinal = 0))
	private void ffml$started(CallbackInfo info) {
		ServerLifecycleHooks.handleServerStarted((MinecraftServer) (Object) this);
	}

	/** The first call is that of a server that wasn't stopped by a crash. */
	@Inject(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;stopServer()V", ordinal = 0))
	private void ffml$stopping(CallbackInfo info) {
		ServerLifecycleHooks.handleServerStopping((MinecraftServer) (Object) this);
		ServerLifecycleHooks.expectServerStopped();
	}

	@Inject(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;onServerCrash(Lnet/minecraft/CrashReport;)V"))
	private void ffml$crashed(CallbackInfo info) {
		ServerLifecycleHooks.expectServerStopped();
	}

	@Inject(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;onServerExit()V"))
	private void ffml$stopped(CallbackInfo info) {
		ServerLifecycleHooks.handleServerStopped((MinecraftServer) (Object) this);
	}

	@Inject(method = "tickServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/ServerTickRateManager;tick()V"))
	private void ffml$beforeTick(BooleanSupplier haveTime, CallbackInfo info) {
		EventHooks.fireServerTickPre(haveTime, (MinecraftServer) (Object) this);
	}

	@Inject(method = "tickServer", at = @At("TAIL"))
	private void ffml$afterTick(BooleanSupplier haveTime, CallbackInfo info) {
		EventHooks.fireServerTickPost(haveTime, (MinecraftServer) (Object) this);
	}
}
