package io.github.cmdralph.fabricatedfml.forge.mixin.lifecycle;

import java.net.Proxy;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.datafixers.DataFixer;
import io.github.cmdralph.fabricatedfml.forge.LanAnnouncer;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.Services;
import net.minecraft.server.WorldStem;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.progress.ChunkProgressListenerFactory;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraftforge.common.ForgeConfig;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What Forge adds to the dedicated server's start. Its own form of the method makes a class that only the client has. */
@Mixin(DedicatedServer.class)
abstract class DedicatedServerMixin extends MinecraftServer {
	@Unique
	private Thread ffml$announcer;

	private DedicatedServerMixin(Thread thread, LevelStorageSource.LevelStorageAccess access, PackRepository packs, WorldStem stem, Proxy proxy,
			DataFixer fixer, Services services, ChunkProgressListenerFactory progress) {
		super(thread, access, packs, stem, proxy, fixer, services, progress);
	}

	@Inject(method = "initServer", cancellable = true, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/server/players/GameProfileCache;setUsesAuthentication(Z)V"))
	private void ffml$aboutToStart(CallbackInfoReturnable<Boolean> info) {
		if (!ServerLifecycleHooks.handleServerAboutToStart(this)) info.setReturnValue(false);
	}

	/** The time that loading the world took is no lag to catch up with. */
	@Inject(method = "initServer", at = @At(value = "FIELD",
			target = "Lnet/minecraft/server/dedicated/DedicatedServerProperties;announcePlayerAchievements:Ljava/lang/Boolean;", ordinal = 0))
	private void ffml$loaded(CallbackInfoReturnable<Boolean> info) {
		nextTickTime = Util.getMillis();
	}

	@ModifyReturnValue(method = "initServer", at = @At("TAIL"))
	private boolean ffml$starting(boolean hasStarted) {
		if (ForgeConfig.SERVER.advertiseDedicatedServerToLan.get()) {
			ffml$announcer = new LanAnnouncer(getMotd(), getPort());
			ffml$announcer.start();
		}
		return ServerLifecycleHooks.handleServerStarting(this) && hasStarted;
	}

	@Inject(method = {"onServerExit", "stopServer"}, at = @At("HEAD"))
	private void ffml$stopAnnouncing(CallbackInfo info) {
		if (ffml$announcer != null) ffml$announcer.interrupt();
	}
}
