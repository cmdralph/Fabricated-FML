package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.cmdralph.fabricatedfml.forge.CraftingRemainders;
import io.github.cmdralph.fabricatedfml.forge.Fuels;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forge's furnaces in the game's methods, which Fabric API's fuel values and remainders are in: the burn time of the item
 * and its event, what a fuel leaves, and results as the recipe makes them from what is in the furnace.
 */
@Mixin(value = AbstractFurnaceBlockEntity.class, priority = 1100)
abstract class AbstractFurnaceBlockEntityMixin {
	@Shadow
	@Final
	private RecipeType<? extends AbstractCookingRecipe> recipeType;

	/** The furnace of the running tick, for the recipe: the methods that ask it for its result are static. */
	@Unique
	private static AbstractFurnaceBlockEntity ffml$ticking;
	@Unique
	private static ItemStack ffml$result;

	@ModifyReturnValue(method = "getBurnDuration", at = @At("RETURN"))
	private int ffml$burnTime(int known, ItemStack fuel) {
		return fuel.isEmpty() ? known : Fuels.burnTime(fuel, recipeType, known);
	}

	@ModifyReturnValue(method = "isFuel", at = @At("RETURN"))
	private static boolean ffml$isFuel(boolean known, ItemStack fuel) {
		return fuel.isEmpty() ? known : Fuels.isFuel(fuel, null);
	}

	/** An item may burn in some furnaces only. */
	@WrapOperation(method = "canPlaceItem", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;isFuel(Lnet/minecraft/world/item/ItemStack;)Z"))
	private boolean ffml$isFuelHere(ItemStack fuel, Operation<Boolean> original) {
		return fuel.isEmpty() ? original.call(fuel) : Fuels.isFuel(fuel, recipeType);
	}

	/** A Forge item's remainder takes the slot without the stack shrinking, as in Forge. */
	@WrapWithCondition(method = "serverTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"))
	private static boolean ffml$leaveRemainder(ItemStack fuel, int used, @Local(argsOnly = true) AbstractFurnaceBlockEntity furnace) {
		ItemStack left = CraftingRemainders.ofForge(fuel);

		if (left == null) {
			return true;
		}

		if (!fuel.hasCraftingRemainingItem()) {
			left = fuel.copy();
			left.shrink(used);
		}

		furnace.setItem(1, left);
		return false;
	}

	@ModifyVariable(method = "serverTick", at = @At("HEAD"), argsOnly = true)
	private static AbstractFurnaceBlockEntity ffml$ticking(AbstractFurnaceBlockEntity furnace) {
		ffml$ticking = furnace;
		return furnace;
	}

	/** Kept no longer than the tick, as it holds its world, and through that the server. */
	@Inject(method = "serverTick", at = @At("RETURN"))
	private static void ffml$ticked(CallbackInfo info) {
		ffml$ticking = null;
		ffml$result = null;
	}

	/** A mod's recipe may make its result from the input. The game's recipes give a copy, which is left out each tick. */
	@SuppressWarnings("unchecked")
	@ModifyExpressionValue(method = {"canBurn", "burn"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/crafting/Recipe;getResultItem(Lnet/minecraft/core/RegistryAccess;)Lnet/minecraft/world/item/ItemStack;"))
	private static ItemStack ffml$assemble(ItemStack result, RegistryAccess access, Recipe<?> recipe) {
		// Outside a tick, where a mod may ask for itself, there is no furnace to make it from.
		ffml$result = ffml$ticking == null || recipe.getClass().getName().startsWith("net.minecraft.") ? result
				: ((Recipe<Container>) recipe).assemble(ffml$ticking, access);
		return ffml$result;
	}

	/** The game makes room for one more item; a recipe's result may be more than one. */
	@ModifyReturnValue(method = "canBurn", at = @At("RETURN"))
	private static boolean ffml$fits(boolean fits, RegistryAccess access, Recipe<?> recipe, NonNullList<ItemStack> items, int limit) {
		ItemStack output = items.get(2);

		if (!fits || output.isEmpty()) {
			return fits;
		}

		int total = output.getCount() + ffml$result.getCount();
		return total <= limit && total <= output.getMaxStackSize() || total <= ffml$result.getMaxStackSize();
	}

	@ModifyArg(method = "burn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;grow(I)V"))
	private static int ffml$resultCount(int one) {
		return ffml$result.getCount();
	}
}
