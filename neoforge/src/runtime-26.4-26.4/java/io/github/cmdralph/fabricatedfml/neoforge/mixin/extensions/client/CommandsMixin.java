package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import io.github.cmdralph.fabricatedfml.neoforge.ClientOnlyCommands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NeoForge's mods make commands of the client with the game's own methods. Fabric API has other methods for those, and in
 * the game's it refuses whatever a server couldn't send, so this comes before it.
 */
@Mixin(value = Commands.class, priority = 900)
abstract class CommandsMixin {
	@Inject(method = "literal", at = @At("HEAD"), cancellable = true)
	private static void ffml$literal(String name, CallbackInfoReturnable<LiteralArgumentBuilder<CommandSourceStack>> cir) {
		if (ClientOnlyCommands.ADDING.isBound()) {
			cir.setReturnValue(LiteralArgumentBuilder.literal(name));
		}
	}

	@Inject(method = "argument", at = @At("HEAD"), cancellable = true)
	private static void ffml$argument(String name, ArgumentType<?> type, CallbackInfoReturnable<RequiredArgumentBuilder<CommandSourceStack, ?>> cir) {
		if (ClientOnlyCommands.ADDING.isBound()) {
			cir.setReturnValue(RequiredArgumentBuilder.argument(name, type));
		}
	}
}
