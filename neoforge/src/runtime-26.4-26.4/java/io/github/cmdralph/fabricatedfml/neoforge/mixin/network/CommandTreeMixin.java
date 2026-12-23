package io.github.cmdralph.fabricatedfml.neoforge.mixin.network;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.tree.RootCommandNode;
import io.github.cmdralph.fabricatedfml.neoforge.network.OtherClients;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.filters.CommandTrees;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** A client without NeoForge can't read a command tree that names one of NeoForge's argument types. */
@Mixin(SuggestionBox.class)
abstract class CommandTreeMixin {
	@ModifyArg(method = "toPacket", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/network/protocol/game/ClientboundCommandsPacket;<init>(Lcom/mojang/brigadier/tree/RootCommandNode;Lnet/minecraft/network/protocol/game/ClientboundCommandsPacket$NodeInspector;)V"))
	private RootCommandNode<SuggestionContext> ffml$forOthers(RootCommandNode<SuggestionContext> root,
			@Local(argsOnly = true) ServerPlayer player) {
		if (!player.connection.getConnectionType().isOther()) return root;
		return CommandTrees.keep(root, type -> !OtherClients.isNeoForges(
				BuiltInRegistries.COMMAND_ARGUMENT_TYPE.getKey(SerializableArgument.unwrapOrThrow(type).type())));
	}
}
