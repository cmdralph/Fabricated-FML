package io.github.cmdralph.fabricatedfml.neoforge.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.inventory.AbstractContainerMenu;

/** What a NeoForge mod sends along with a menu, asked for as NeoForge asks on this Minecraft. */
public final class MenuData {
	private MenuData() {
	}

	public static void write(MenuProvider provider, ServerPlayer player, AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
		provider.writeClientSideData(player, menu, buffer);
	}
}
