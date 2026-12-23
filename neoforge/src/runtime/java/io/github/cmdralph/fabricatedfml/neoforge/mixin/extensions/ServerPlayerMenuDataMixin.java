package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.neoforge.network.MenuData;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.neoforged.neoforge.common.util.FriendlyByteBufUtil;
import net.neoforged.neoforge.network.payload.AdvancedOpenScreenPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A menu opened the game's way, which Fabric API builds on, with what its NeoForge mod sends along. It goes around
 * Fabric API's redirect of the same call, which a menu without such data still goes through.
 *
 * <p>From Minecraft 26.4 on NeoForge's hook of the method sends the data itself, but it is only applied for mods that
 * use enough of NeoForge to need it. This is for both forms: with the hook, this call is reached without data.
 */
@Mixin(ServerPlayer.class)
abstract class ServerPlayerMenuDataMixin {
	@WrapOperation(method = "openMenu(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"))
	private void ffml$menuData(ServerGamePacketListenerImpl connection, Packet<?> packet, Operation<Void> original,
			@Local(argsOnly = true) MenuProvider provider, @Local AbstractContainerMenu menu) {
		ServerPlayer player = (ServerPlayer) (Object) this;
		byte[] data = FriendlyByteBufUtil.writeCustomData(buffer -> MenuData.write(provider, player, menu, buffer), player.registryAccess());
		if (data.length == 0) {
			original.call(connection, packet);
			return;
		}
		connection.send(new ClientboundCustomPayloadPacket(
				new AdvancedOpenScreenPayload(menu.containerId, menu.getType(), provider.getDisplayName(), data)));
	}
}
