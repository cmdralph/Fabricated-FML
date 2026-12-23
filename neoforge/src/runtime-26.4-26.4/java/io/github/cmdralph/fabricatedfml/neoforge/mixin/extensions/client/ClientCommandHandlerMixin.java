package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.neoforge.ClientOnlyCommands;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.ClientCommandHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ClientCommandHandler.class, remap = false)
abstract class ClientCommandHandlerMixin {
	@WrapOperation(method = "mergeServerCommands(Lcom/mojang/brigadier/CommandDispatcher;Lnet/minecraft/commands/CommandBuildContext;)Lnet/minecraft/commands/SuggestionBox;",
			at = @At(value = "INVOKE", target = "Lnet/neoforged/bus/api/IEventBus;post(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;"))
	private static Event ffml$adding(IEventBus bus, Event event, Operation<Event> original) {
		return ScopedValue.where(ClientOnlyCommands.ADDING, true).call(() -> original.call(bus, event));
	}
}
