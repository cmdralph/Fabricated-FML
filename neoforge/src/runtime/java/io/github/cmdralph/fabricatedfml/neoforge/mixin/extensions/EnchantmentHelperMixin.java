package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** What the enchanting table offers an item: NeoForge's items have their say, around Fabric API's. */
@Mixin(EnchantmentHelper.class)
abstract class EnchantmentHelperMixin {
	@SuppressWarnings("deprecation")
	@WrapOperation(method = "lambda$getAvailableEnchantmentResults$0",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/enchantment/Enchantment;isPrimaryItem(Lnet/minecraft/world/item/ItemStack;)Z"))
	private static boolean ffml$primaryItem(Enchantment enchantment, ItemStack stack, Operation<Boolean> original,
			@Local(argsOnly = true) Holder<Enchantment> holder) {
		boolean item = stack.isPrimaryItemFor(holder);
		// NeoForge's default answers as the game does; an item that answers otherwise means it.
		return item == enchantment.isPrimaryItem(stack) ? original.call(enchantment, stack) : item;
	}
}
