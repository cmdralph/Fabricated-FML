package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.tree.RootCommandNode;
import io.github.cmdralph.fabricatedfml.neoforge.network.OtherClients;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.synchronization.ArgumentTypeInfos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.filters.CommandTrees;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** A client without NeoForge can't read a command tree that names an argument type of NeoForge's or of its mods'. */
@Mixin(Commands.class)
abstract class CommandTreeMixin {
	@ModifyArg(method = "sendCommands", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/network/protocol/game/ClientboundCommandsPacket;<init>(Lcom/mojang/brigadier/tree/RootCommandNode;Lnet/minecraft/network/protocol/game/ClientboundCommandsPacket$NodeInspector;)V"))
	private RootCommandNode<CommandSourceStack> ffml$forOthers(RootCommandNode<CommandSourceStack> root,
			@Local(argsOnly = true) ServerPlayer player) {
		if (!player.connection.getConnectionType().isOther()) return root;
		return CommandTrees.keep(root, type -> !OtherClients.isLeftOut(Registries.COMMAND_ARGUMENT_TYPE.identifier(),
				BuiltInRegistries.COMMAND_ARGUMENT_TYPE.getKey(ArgumentTypeInfos.byClass(type))));
	}
}
