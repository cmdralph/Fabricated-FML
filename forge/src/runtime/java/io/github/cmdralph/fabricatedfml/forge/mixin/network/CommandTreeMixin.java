package io.github.cmdralph.fabricatedfml.forge.mixin.network;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.tree.RootCommandNode;
import io.github.cmdralph.fabricatedfml.forge.network.OtherClients;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** A player's commands as their client can read them, cleaned before they are written into the packet. */
@Mixin(Commands.class)
abstract class CommandTreeMixin {
	@ModifyArg(method = "sendCommands", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/network/protocol/game/ClientboundCommandsPacket;<init>(Lcom/mojang/brigadier/tree/RootCommandNode;)V"))
	private RootCommandNode<SharedSuggestionProvider> ffml$forOthers(RootCommandNode<SharedSuggestionProvider> root,
			@Local(argsOnly = true) ServerPlayer player) {
		return NetworkHooks.isVanillaConnection(player.connection.connection) ? OtherClients.commands(root) : root;
	}
}
