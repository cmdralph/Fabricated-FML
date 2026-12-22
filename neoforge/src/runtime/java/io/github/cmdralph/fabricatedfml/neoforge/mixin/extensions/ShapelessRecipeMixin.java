package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.RecipeMatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** An ingredient that looks at more than the item has to be tried on the stacks themselves. */
@Mixin(ShapelessRecipe.class)
abstract class ShapelessRecipeMixin {
	@Shadow
	@Final
	private List<Ingredient> ingredients;
	public boolean isSimple;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void ffml$isSimple(CallbackInfo info) {
		isSimple = ingredients.stream().allMatch(Ingredient::isSimple);
	}

	@Inject(method = "matches(Lnet/minecraft/world/item/crafting/CraftingInput;Lnet/minecraft/world/level/Level;)Z", at = @At("HEAD"), cancellable = true)
	private void ffml$matches(CraftingInput input, Level level, CallbackInfoReturnable<Boolean> result) {
		if (isSimple) return;
		List<ItemStack> stacks = new ArrayList<>(input.ingredientCount());
		for (ItemStack stack : input.items()) {
			if (!stack.isEmpty()) stacks.add(stack);
		}
		result.setReturnValue(stacks.size() == ingredients.size() && RecipeMatcher.findMatches(stacks, ingredients) != null);
	}
}
