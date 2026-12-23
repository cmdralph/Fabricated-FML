package io.github.cmdralph.fabricatedfml.neoforge.mixin.blockbreak;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * What NeoForge changes about breaking a block, in the game's method, which Fabric API's break events stay in: the
 * break event, the block's say in its removal and its harvest, and the event for a tool that breaks. The block is removed
 * before the tool takes its damage, as in the game; NeoForge does it after.
 */
@Mixin(ServerPlayerGameMode.class)
abstract class ServerPlayerGameModeMixin {
	@Shadow
	@Final
	protected ServerPlayer player;

	@Shadow
	protected ServerLevel level;

	@Shadow
	private GameType gameModeForPlayer;

	@WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;canDestroyBlock(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;)Z"))
	private boolean ffml$breakEvent(ItemStack stack, BlockState state, Level in, BlockPos pos, Player by, Operation<Boolean> original) {
		// A no that isn't the stack's own is another mixin's, and stays one. The event asks the stack itself.
		if (!original.call(stack, state, in, pos, by) && stack.canDestroyBlock(state, in, pos, by)) {
			return false;
		}

		return !CommonHooks.fireBlockBreak(in, gameModeForPlayer, by, pos, state).isCanceled();
	}

	@WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
	private boolean ffml$removedByPlayer(ServerLevel in, BlockPos pos, boolean moved, Operation<Boolean> original,
			@Local(name = "adjustedState") BlockState state, @Share("harvest") LocalBooleanRef harvest) {
		harvest.set(!player.preventsBlockDrops() && state.canHarvestBlock(in, pos, player));
		return state.onDestroyedByPlayer(in, pos, player, player.getMainHandItem().copy(), harvest.get(), in.getFluidState(pos));
	}

	@ModifyExpressionValue(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;hasCorrectToolForDrops(Lnet/minecraft/world/level/block/state/BlockState;)Z"))
	private boolean ffml$harvest(boolean original, @Share("harvest") LocalBooleanRef harvest) {
		return harvest.get();
	}

	@Inject(method = "destroyBlock", at = @At("TAIL"))
	private void ffml$toolBroke(BlockPos pos, CallbackInfoReturnable<Boolean> info, @Local(name = "itemStack") ItemStack held,
			@Local(name = "destroyedWith") ItemStack before) {
		if (held.isEmpty() && !before.isEmpty()) {
			EventHooks.onPlayerDestroyItem(player, before, InteractionHand.MAIN_HAND);
		}
	}
}
