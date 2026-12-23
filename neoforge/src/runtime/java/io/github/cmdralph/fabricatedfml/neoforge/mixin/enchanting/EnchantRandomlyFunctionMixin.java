package io.github.cmdralph.fabricatedfml.neoforge.mixin.enchanting;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.neoforge.EnchantmentSupport;
import net.minecraft.core.Holder;
import net.minecraft.world.level.storage.loot.functions.EnchantRandomlyFunction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A loot table's random enchantment asks NeoForge's item which enchantments it takes. */
@Mixin(EnchantRandomlyFunction.class)
abstract class EnchantRandomlyFunctionMixin {
	@WrapOperation(method = "lambda$run$1", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/item/enchantment/Enchantment;canEnchant(Lnet/minecraft/world/item/ItemStack;)Z"))
	private static boolean ffml$supports(Enchantment enchantment, ItemStack stack, Operation<Boolean> original,
			@Local(argsOnly = true) Holder<Enchantment> holder) {
		return EnchantmentSupport.supports(enchantment, stack, holder, original);
	}
}
