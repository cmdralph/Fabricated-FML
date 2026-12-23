package io.github.cmdralph.fabricatedfml.neoforge.mixin.menu;

import java.util.OptionalInt;
import java.util.function.Consumer;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuProvider;
import net.fabricmc.fabric.api.menu.v1.FabricMenuProvider;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import org.spongepowered.asm.mixin.Mixin;

/**
 * NeoForge's way of opening a menu, which sends the data a provider writes for the client and posts the event. Fabric
 * API's extended providers keep the game's way, which sends their data.
 */
@Mixin(ServerPlayer.class)
abstract class ServerPlayerMixin {
	@WrapMethod(method = "openMenu(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;")
	private OptionalInt ffml$openMenu(MenuProvider provider, Operation<OptionalInt> original) {
		ServerPlayer player = (ServerPlayer) (Object) this;
		boolean extended = provider instanceof ExtendedMenuProvider
				|| provider instanceof SimpleMenuProvider simple && ((SimpleMenuProviderAccess) (Object) simple).ffml$menuConstructor() instanceof ExtendedMenuProvider;

		// A provider that keeps the open screen is Fabric API's to handle too.
		if (provider != null && !extended && ((FabricMenuProvider) provider).shouldCloseCurrentScreen()) {
			return player.openMenu(provider, (Consumer<RegistryFriendlyByteBuf>) null);
		}

		OptionalInt opened = original.call(provider);

		if (opened.isPresent()) {
			NeoForge.EVENT_BUS.post(new PlayerContainerEvent.Open(player, player.containerMenu));
		}

		return opened;
	}
}
