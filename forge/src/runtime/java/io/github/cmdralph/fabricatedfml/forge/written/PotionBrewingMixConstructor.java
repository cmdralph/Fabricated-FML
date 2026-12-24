package io.github.cmdralph.fabricatedfml.forge.written;

import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.registries.IForgeRegistry;

/**
 * Forge's constructor of a brewing recipe. The registry is where Forge looks up the delegates, which here are the game's own
 * holders, so the game's constructor does all of it ({@code BrewingMixMixin}).
 */
public abstract class PotionBrewingMixConstructor<T> extends PotionBrewing.Mix<T> {
	private PotionBrewingMixConstructor(IForgeRegistry<T> registry, T from, Ingredient ingredient, T to) {
		super(from, ingredient, to);
	}
}
