package io.github.cmdralph.fabricatedfml.forge.mixin.extensions;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import io.github.cmdralph.fabricatedfml.forge.CraftingRemainders;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Containers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraftforge.common.brewing.BrewingRecipeRegistry;
import net.minecraftforge.event.ForgeEventFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forge's brewing in the game's method, which Fabric API's remainders are in. It is there for every mod, as the stand
 * starts brewing by Forge's recipe registry whatever the mods are.
 */
@Mixin(value = BrewingStandBlockEntity.class, priority = 1100)
abstract class BrewingStandBlockEntityMixin {
	@Inject(method = "doBrew", at = @At("HEAD"), cancellable = true)
	private static void ffml$attempt(Level level, BlockPos pos, NonNullList<ItemStack> slots, CallbackInfo info) {
		if (ForgeEventFactory.onPotionAttemptBrew(slots)) {
			info.cancel();
		}
	}

	/** The registry has the game's own mixing among its recipes, and Fabric API adds its recipes to that. */
	@WrapOperation(method = "doBrew", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/alchemy/PotionBrewing;mix(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
	private static ItemStack ffml$brew(ItemStack ingredient, ItemStack bottle, Operation<ItemStack> original) {
		ItemStack brewed = BrewingRecipeRegistry.getOutput(bottle, ingredient);
		return brewed.isEmpty() ? bottle : brewed;
	}

	@Inject(method = "doBrew", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"))
	private static void ffml$brewed(Level level, BlockPos pos, NonNullList<ItemStack> slots, CallbackInfo info,
			@Share("remainder") LocalRef<ItemStack> remainder) {
		ForgeEventFactory.onPotionBrewed(slots);
		ItemStack ingredient = slots.get(3);
		// The game, and so Fabric API, asks a stack that is used up by then, which for the last of it is air and leaves nothing.
		remainder.set(ingredient.getCount() == 1 ? CraftingRemainders.of(ingredient) : CraftingRemainders.ofForge(ingredient));
	}

	/** Where Forge's item has said what it leaves, the game is not to ask. */
	@WrapOperation(method = "doBrew", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/Item;hasCraftingRemainingItem()Z"))
	private static boolean ffml$askForRemainder(Item item, Operation<Boolean> original,
			@Share("remainder") LocalRef<ItemStack> remainder) {
		return remainder.get() == null && original.call(item);
	}

	/** The second of the method's two writes to a slot puts back what is left of the ingredient. */
	@ModifyArg(method = "doBrew", index = 1, at = @At(value = "INVOKE", ordinal = 1, target = "Lnet/minecraft/core/NonNullList;set(ILjava/lang/Object;)Ljava/lang/Object;"))
	private static Object ffml$leaveRemainder(Object ingredient, @Local(argsOnly = true) Level level,
			@Local(argsOnly = true) BlockPos pos, @Share("remainder") LocalRef<ItemStack> remainder) {
		ItemStack left = remainder.get();

		if (left == null || left.isEmpty()) {
			return ingredient;
		}

		if (((ItemStack) ingredient).isEmpty()) {
			return left;
		}

		Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), left);
		return ingredient;
	}
}
