package io.github.cmdralph.fabricatedfml.neoforge;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;

/** NeoForge lets an item say which enchantments can be put on it. */
public final class EnchantmentSupport {
	private EnchantmentSupport() {
	}

	/**
	 * @param original the game's check of the enchantment's items, which Fabric API lets an item answer too: it stays the
	 *                 answer for an item that says nothing of its own through NeoForge
	 */
	public static boolean supports(Enchantment enchantment, ItemStack stack, Holder<Enchantment> holder, Operation<Boolean> original) {
		boolean item = stack.supportsEnchantment(holder);
		return item == enchantment.isSupportedItem(stack) ? original.call(enchantment, stack) : item;
	}
}
