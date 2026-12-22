package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerList.class)
abstract class PlayerListMixin {
	@Inject(method = "placeNewPlayer", at = @At("TAIL"))
	private void ffml$loggedIn(Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo info) {
		EventHooks.firePlayerLoggedIn(player);
	}

	@Inject(method = "remove", at = @At("HEAD"))
	private void ffml$loggedOut(ServerPlayer player, CallbackInfo info) {
		EventHooks.firePlayerLoggedOut(player);
	}
}
