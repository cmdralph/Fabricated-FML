package io.github.cmdralph.fabricatedfml.neoforge.mixin.movement;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.ItemAbilities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A hook stays out for any item that can cast a line, as NeoForge's item abilities say, not only for the game's rod. */
@Mixin(FishingHook.class)
abstract class FishingHookMixin {
	@WrapOperation(method = "shouldStopFishing", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/item/ItemStack;is(Ljava/lang/Object;)Z"))
	private boolean ffml$rod(ItemStack stack, Object rod, Operation<Boolean> original) {
		return stack.canPerformAction(ItemAbilities.FISHING_ROD_CAST) || original.call(stack, rod);
	}
}
