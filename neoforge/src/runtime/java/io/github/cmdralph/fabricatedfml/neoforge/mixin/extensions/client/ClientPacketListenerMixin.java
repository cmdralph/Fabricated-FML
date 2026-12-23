package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.DimensionTransitionScreenManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge's event for the player that takes the old one's place and mods' screens for a change of dimension, in the game's
 * method that Fabric API needs kept.
 */
@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
	@Unique private @Nullable ResourceKey<Level> ffml$to;
	@Unique private @Nullable ResourceKey<Level> ffml$from;

	/** The game's method, which NeoForge's version of has the dimensions as arguments too. A player that died sees the game's screen. */
	@WrapOperation(method = "handleRespawn", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;"
			+ "startWaitingForNewLevel(Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/client/multiplayer/ClientLevel;"
			+ "Lnet/minecraft/client/gui/screens/LevelLoadingScreen$Reason;)V"))
	private void ffml$waitBetween(ClientPacketListener self, LocalPlayer player, ClientLevel level, LevelLoadingScreen.Reason reason,
			Operation<Void> original, @Local(name = "oldPlayer") LocalPlayer oldPlayer) {
		if (!oldPlayer.isDeadOrDying()) {
			ffml$to = level.dimension();
			ffml$from = oldPlayer.level().dimension();
		}
		original.call(self, player, level, reason);
		ffml$to = null;
		ffml$from = null;
	}

	@WrapOperation(method = "startWaitingForNewLevel(Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/client/multiplayer/ClientLevel;"
			+ "Lnet/minecraft/client/gui/screens/LevelLoadingScreen$Reason;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceKey;)V",
			at = @At(value = "INVOKE", remap = false, target = "Lnet/neoforged/neoforge/client/DimensionTransitionScreenManager;getScreen("
					+ "Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceKey;)"
					+ "Lnet/neoforged/neoforge/client/DimensionTransitionScreenManager$ReceivingLevelScreenFactory;"), require = 0)
	private DimensionTransitionScreenManager.ReceivingLevelScreenFactory ffml$screenBetween(@Nullable ResourceKey<Level> to,
			@Nullable ResourceKey<Level> from, Operation<DimensionTransitionScreenManager.ReceivingLevelScreenFactory> original) {
		return original.call(to == null ? ffml$to : to, from == null ? ffml$from : from);
	}

	@Inject(method = "handleRespawn",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;addEntity(Lnet/minecraft/world/entity/Entity;)V"))
	private void ffml$respawned(ClientboundRespawnPacket packet, CallbackInfo ci, @Local(name = "oldPlayer") LocalPlayer oldPlayer,
			@Local(name = "newPlayer") LocalPlayer newPlayer) {
		ClientHooks.firePlayerRespawn(Minecraft.getInstance().gameMode, oldPlayer, newPlayer, newPlayer.connection.getConnection());
	}
}
