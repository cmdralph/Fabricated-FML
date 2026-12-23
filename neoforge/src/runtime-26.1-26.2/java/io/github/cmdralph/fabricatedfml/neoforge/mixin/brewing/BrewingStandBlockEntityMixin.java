package io.github.cmdralph.fabricatedfml.neoforge.mixin.brewing;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.neoforged.neoforge.event.EventHooks;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NeoForge's {@code PotionBrewEvent} where a stand brews. The remainder of the ingredient is asked for before one of it is
 * used up, as NeoForge does: the game asks afterwards, which loses the remainder of the last one.
 */
@Mixin(BrewingStandBlockEntity.class)
abstract class BrewingStandBlockEntityMixin {
	@Inject(method = "doBrew", cancellable = true,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/core/NonNullList;get(I)Ljava/lang/Object;", ordinal = 0))
	private static void ffml$attempt(CallbackInfo ci, @Local(argsOnly = true) NonNullList<ItemStack> items) {
		if (EventHooks.onPotionAttemptBrew(items)) {
			ci.cancel();
		}
	}

	@Inject(method = "doBrew", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"))
	private static void ffml$brewed(CallbackInfo ci, @Local(argsOnly = true) NonNullList<ItemStack> items,
			@Local(name = "ingredient") ItemStack ingredient, @Share("remainder") LocalRef<ItemStackTemplate> remainder) {
		EventHooks.onPotionBrewed(items);
		remainder.set(ingredient.getCraftingRemainder());
	}

	@WrapOperation(method = "doBrew", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/item/Item;getCraftingRemainder()Lnet/minecraft/world/item/ItemStackTemplate;"))
	private static @Nullable ItemStackTemplate ffml$askedBefore(Item item, Operation<ItemStackTemplate> original,
			@Share("remainder") LocalRef<ItemStackTemplate> remainder) {
		return remainder.get();
	}
}
