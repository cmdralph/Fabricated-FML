package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredientSerializer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.common.crafting.CraftingHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forge's reader of ingredients takes every object, before Fabric API's own check of {@code fabric:type} is reached, so it
 * has to know Fabric's custom ingredients.
 */
@Mixin(value = CraftingHelper.class, remap = false)
abstract class CraftingHelperMixin {
	@Inject(method = "getIngredient(Lcom/google/gson/JsonElement;Z)Lnet/minecraft/world/item/crafting/Ingredient;", at = @At("HEAD"),
			cancellable = true)
	private static void ffml$fabricIngredient(JsonElement json, boolean allowEmpty, CallbackInfoReturnable<Ingredient> callback) {
		if (json == null || !json.isJsonObject()) return;
		JsonObject object = json.getAsJsonObject();
		if (object.has("type") || !object.has("fabric:type")) return;
		ResourceLocation type = new ResourceLocation(GsonHelper.getAsString(object, "fabric:type"));
		CustomIngredientSerializer<?> serializer = CustomIngredientSerializer.get(type);
		if (serializer == null) throw new IllegalArgumentException("Unknown custom ingredient serializer " + type);
		callback.setReturnValue(serializer.read(object).toVanilla());
	}
}
