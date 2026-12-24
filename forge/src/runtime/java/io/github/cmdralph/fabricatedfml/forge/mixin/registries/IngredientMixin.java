package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import net.fabricmc.fabric.api.recipe.v1.ingredient.FabricIngredient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.common.crafting.CraftingHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forge's ingredients beside Fabric API's. Both send their own with the number -1 and a name; Fabric API's reader throws on a
 * name it doesn't know, so this one, applied before it, takes Forge's names first.
 */
@Mixin(value = Ingredient.class, priority = 900)
abstract class IngredientMixin {
	@Inject(method = "fromNetwork", at = @At("HEAD"), cancellable = true)
	private static void ffml$forgeIngredient(FriendlyByteBuf buffer, CallbackInfoReturnable<Ingredient> callback) {
		int start = buffer.readerIndex();
		if (buffer.readVarInt() == -1) {
			ResourceLocation type = buffer.readResourceLocation();
			if (CraftingHelperAccess.ffml$serializers().containsKey(type)) {
				callback.setReturnValue(CraftingHelper.getIngredient(type, buffer));
				return;
			}
		}
		buffer.readerIndex(start);
	}

	/**
	 * A Fabric custom ingredient writes itself, or its items for a client that doesn't know it. Forge asks an ingredient that
	 * isn't vanilla for a serializer of Forge's, which it cannot have.
	 */
	@Inject(method = "isVanilla", at = @At("HEAD"), cancellable = true)
	private void ffml$fabricIsSentAsItems(CallbackInfoReturnable<Boolean> callback) {
		if (((FabricIngredient) this).getCustomIngredient() != null) callback.setReturnValue(true);
	}

	/** Forge's recipes match such an ingredient by items alone, without testing the stack. */
	@Inject(method = "isSimple", at = @At("HEAD"), cancellable = true)
	private void ffml$fabricMayNeedTesting(CallbackInfoReturnable<Boolean> callback) {
		if (((FabricIngredient) this).requiresTesting()) callback.setReturnValue(false);
	}
}
