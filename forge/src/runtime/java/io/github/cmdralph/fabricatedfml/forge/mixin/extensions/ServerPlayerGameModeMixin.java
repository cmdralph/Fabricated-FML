package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.event.ForgeEventFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forge's part in breaking a block, in the game's method, which Fabric API's events are in. It is there for every mod: the
 * experience of ores and spawners comes from here, as Forge's blocks no longer drop it by themselves. The priority lets
 * the last injector see a breaking that Fabric API's called off.
 */
@Mixin(value = ServerPlayerGameMode.class, priority = 1100)
abstract class ServerPlayerGameModeMixin {
	@Shadow
	protected ServerLevel level;
	@Shadow
	@Final
	protected ServerPlayer player;
	@Shadow
	private GameType gameModeForPlayer;

	@Shadow
	public abstract boolean isCreative();

	/** Forge asks whether the item may attack the block on the way to its event, and tells the listeners either way. */
	@WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/Item;canAttackBlock(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;)Z"))
	private boolean ffml$breakEvent(Item item, BlockState state, Level at, BlockPos pos, Player who, Operation<Boolean> original,
			@Share("experience") LocalIntRef experience, @Share("state") LocalRef<BlockState> broken) {
		broken.set(state);
		experience.set(ForgeHooks.onBlockBreakEvent(level, gameModeForPlayer, player, pos));
		return experience.get() != -1;
	}

	@WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;blockActionRestricted(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/GameType;)Z"))
	private boolean ffml$startBreak(ServerPlayer who, Level at, BlockPos pos, GameType mode, Operation<Boolean> original) {
		return who.getMainHandItem().onBlockStartBreak(pos, who) || original.call(who, at, pos, mode);
	}

	/** Forge's removal calls this itself, so that a block may do without. Fabric API's event before it stays where it is. */
	@WrapWithCondition(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;playerWillDestroy(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/player/Player;)V"))
	private boolean ffml$leaveToRemoval(Block block, Level at, BlockPos pos, BlockState state, Player who) {
		return false;
	}

	@WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
	private boolean ffml$remove(ServerLevel at, BlockPos pos, boolean moving, Operation<Boolean> original,
			@Share("harvest") LocalBooleanRef harvest, @Share("removed") LocalBooleanRef removed) {
		BlockState state = at.getBlockState(pos);
		harvest.set(!isCreative() && state.canHarvestBlock(at, pos, player));
		removed.set(state.onDestroyedByPlayer(at, pos, player, harvest.get(), at.getFluidState(pos)));
		return removed.get();
	}

	/** Asked before the block was gone; asking again would post Forge's harvest event a second time. */
	@WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;hasCorrectToolForDrops(Lnet/minecraft/world/level/block/state/BlockState;)Z"))
	private boolean ffml$harvest(ServerPlayer who, BlockState state, Operation<Boolean> original,
			@Share("harvest") LocalBooleanRef harvest) {
		return harvest.get();
	}

	@Inject(method = "destroyBlock", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/world/item/ItemStack;mineBlock(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;)V"))
	private void ffml$toolBroke(BlockPos pos, CallbackInfoReturnable<Boolean> info, @Local(ordinal = 0) ItemStack held,
			@Local(ordinal = 1) ItemStack before) {
		if (held.isEmpty() && !before.isEmpty()) {
			ForgeEventFactory.onPlayerDestroyItem(player, before, InteractionHand.MAIN_HAND);
		}
	}

	/** The last return, which a creative player doesn't reach. The game's jar has no variables left there to take. */
	@Inject(method = "destroyBlock", at = @At("TAIL"))
	private void ffml$experience(BlockPos pos, CallbackInfoReturnable<Boolean> info, @Share("state") LocalRef<BlockState> broken,
			@Share("experience") LocalIntRef experience, @Share("removed") LocalBooleanRef removed) {
		if (removed.get() && experience.get() > 0) {
			broken.get().getBlock().popExperience(level, pos, experience.get());
		}
	}

	/** Forge tells the client the block is gone before the listeners are asked, so whatever stops it later puts it back. */
	@Inject(method = "destroyBlock", at = @At("RETURN"))
	private void ffml$stillThere(BlockPos pos, CallbackInfoReturnable<Boolean> info) {
		if (!info.getReturnValueZ()) {
			player.connection.send(new ClientboundBlockUpdatePacket(level, pos));
		}
	}
}
