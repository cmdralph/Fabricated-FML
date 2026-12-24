package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.cmdralph.fabricatedfml.forge.CraftingRemainders;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** What a Forge item leaves in the crafting grid, over what Fabric API's part of the method found. */
@Mixin(value = Recipe.class, priority = 1100)
interface RecipeMixin<C extends Container> {
	@ModifyReturnValue(method = "getRemainingItems", at = @At("RETURN"))
	private NonNullList<ItemStack> ffml$forgeRemainders(NonNullList<ItemStack> left, C container) {
		for (int slot = 0; slot < left.size(); slot++) {
			ItemStack own = CraftingRemainders.ofForge(container.getItem(slot));

			if (own != null) {
				left.set(slot, own);
			}
		}

		return left;
	}
}
