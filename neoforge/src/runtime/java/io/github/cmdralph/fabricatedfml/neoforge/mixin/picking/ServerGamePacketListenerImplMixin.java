package io.github.cmdralph.fabricatedfml.neoforge.mixin.picking;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A block picked with the mouse is told who picks, as NeoForge's {@code getCloneItemStack} with a player. The priority puts
 * this inside Fabric API's event, which may take the pick over.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 900)
abstract class ServerGamePacketListenerImplMixin {
	@Shadow
	public ServerPlayer player;

	@WrapOperation(method = "handlePickItemFromBlock", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;getCloneItemStack(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Z)Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack ffml$forPlayer(BlockState state, LevelReader level, BlockPos pos, boolean includeData, Operation<ItemStack> original) {
		return state.getCloneItemStack(pos, level, includeData, player);
	}
}
