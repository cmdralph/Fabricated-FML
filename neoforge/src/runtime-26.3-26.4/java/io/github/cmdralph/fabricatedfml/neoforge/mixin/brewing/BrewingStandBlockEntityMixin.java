package io.github.cmdralph.fabricatedfml.neoforge.mixin.brewing;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NeoForge's {@code PotionBrewEvent} where a stand brews. */
@Mixin(BrewingStandBlockEntity.class)
abstract class BrewingStandBlockEntityMixin {
	@Inject(method = "doBrew", cancellable = true,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/core/NonNullList;get(I)Ljava/lang/Object;", ordinal = 0))
	private static void ffml$attempt(CallbackInfo ci, @Local NonNullList<ItemStack> items) {
		if (EventHooks.onPotionAttemptBrew(items)) {
			ci.cancel();
		}
	}

	/** After the three slots are filled, before the ingredient is used up. */
	@Inject(method = "doBrew", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;getItem()Lnet/minecraft/world/item/Item;"))
	private static void ffml$brewed(CallbackInfo ci, @Local NonNullList<ItemStack> items) {
		EventHooks.onPotionBrewed(items);
	}
}
