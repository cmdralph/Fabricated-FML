package io.github.cmdralph.fabricatedfml.neoforge.mixin.useon;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import net.minecraft.stats.Stat;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.UseItemOnBlockEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Using an item on a block as NeoForge does it: {@code UseItemOnBlockEvent}, and on the server the placement events around
 * the item's own use. The low priority puts this inside Fabric's {@code ItemEvents.USE_ON}, which so fires first and once.
 */
@Mixin(value = ItemStack.class, priority = 500)
abstract class ItemStackMixin {
	@WrapOperation(method = "useOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/Item;useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;"))
	private InteractionResult ffml$useOn(Item item, UseOnContext context, Operation<InteractionResult> original,
			@Share("cancelled") LocalBooleanRef cancelled, @Share("placed") LocalBooleanRef placed) {
		UseItemOnBlockEvent event = NeoForge.EVENT_BUS.post(new UseItemOnBlockEvent(context, UseItemOnBlockEvent.UsePhase.ITEM_AFTER_BLOCK));

		if (event.isCanceled()) {
			cancelled.set(true);
			return event.getCancellationResult();
		}

		if (context.getLevel().isClientSide()) {
			return original.call(item, context);
		}

		placed.set(true);
		return CommonHooks.onPlaceItemIntoWorld(context);
	}

	/** A cancelled use counts for nothing, as NeoForge returns at once. */
	@WrapOperation(method = "useOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/InteractionResult$Success;wasItemInteraction()Z"))
	private boolean ffml$notAUse(InteractionResult.Success success, Operation<Boolean> original, @Share("cancelled") LocalBooleanRef cancelled) {
		return !cancelled.get() && original.call(success);
	}

	/** NeoForge's placement has counted the use in the statistics already. */
	@WrapWithCondition(method = "useOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;awardStat(Lnet/minecraft/stats/Stat;)V"))
	private boolean ffml$uncounted(Player player, Stat<?> stat, @Share("placed") LocalBooleanRef placed) {
		return !placed.get();
	}
}
