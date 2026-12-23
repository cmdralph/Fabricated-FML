package io.github.cmdralph.fabricatedfml.neoforge.mixin.menu;

import java.util.OptionalInt;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * What NeoForge adds to opening a menu besides the menu's data, in the game's method that Fabric API builds on: the event,
 * and that a provider may leave the screen before it open, as Fabric API's may.
 */
@Mixin(ServerPlayer.class)
abstract class ServerPlayerMixin {
	private static final String OPEN = "openMenu(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;";

	@WrapOperation(method = OPEN, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;closeContainer()V"))
	private void ffml$close(ServerPlayer player, Operation<Void> original, @Local(argsOnly = true) MenuProvider provider) {
		if (provider.shouldTriggerClientSideContainerClosingOnOpen()) original.call(player);
		else player.doCloseContainer();
	}

	@ModifyReturnValue(method = OPEN, at = @At("RETURN"))
	private OptionalInt ffml$opened(OptionalInt opened) {
		ServerPlayer player = (ServerPlayer) (Object) this;
		if (opened.isPresent()) NeoForge.EVENT_BUS.post(new PlayerContainerEvent.Open(player, player.containerMenu));
		return opened;
	}
}
