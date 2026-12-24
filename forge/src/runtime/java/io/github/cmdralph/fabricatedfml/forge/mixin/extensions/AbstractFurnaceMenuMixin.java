package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.cmdralph.fabricatedfml.forge.Fuels;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The slot for fuel takes what burns in this kind of furnace. */
@Mixin(AbstractFurnaceMenu.class)
abstract class AbstractFurnaceMenuMixin {
	@Shadow
	@Final
	private RecipeType<? extends AbstractCookingRecipe> recipeType;

	@WrapOperation(method = "isFuel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;isFuel(Lnet/minecraft/world/item/ItemStack;)Z"))
	private boolean ffml$isFuelHere(ItemStack fuel, Operation<Boolean> original) {
		return fuel.isEmpty() ? original.call(fuel) : Fuels.isFuel(fuel, recipeType);
	}
}
