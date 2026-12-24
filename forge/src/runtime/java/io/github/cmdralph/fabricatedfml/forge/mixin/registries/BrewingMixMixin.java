package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A brewing recipe has the game's fields, which the game's methods and mods of Fabric read, and Forge's, which mods of Forge
 * that list recipes read. Forge's have the names of the game's and another type, so they are declared here by their
 * Intermediary names, which the game's classes we compile against don't have ({@code by-hand.txt}).
 */
@Mixin(PotionBrewing.Mix.class)
abstract class BrewingMixMixin {
	private Holder.Reference<?> field_8961;
	private Holder.Reference<?> field_8962;

	@Inject(method = "<init>(Ljava/lang/Object;Lnet/minecraft/world/item/crafting/Ingredient;Ljava/lang/Object;)V", at = @At("TAIL"))
	private void ffml$forgeFields(Object from, Ingredient ingredient, Object to, CallbackInfo callback) {
		field_8961 = ffml$holder(from);
		field_8962 = ffml$holder(to);
	}

	/** The game's recipes are of items or of potions. */
	@Unique
	@SuppressWarnings("deprecation")
	private static Holder.Reference<?> ffml$holder(Object value) {
		if (value instanceof Item item) return item.builtInRegistryHolder();
		if (BuiltInRegistries.POTION.wrapAsHolder((Potion) value) instanceof Holder.Reference<Potion> potion) return potion;
		throw new IllegalStateException("A brewing recipe names a potion that isn't registered: " + value);
	}
}
