package io.github.cmdralph.fabricatedfml.forge;

import net.fabricmc.fabric.api.registry.FuelRegistry;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.event.ForgeEventFactory;
import org.jetbrains.annotations.Nullable;

/** Forge's two steps to a fuel's time, with the value the game and Fabric API have where Forge takes it from its own table. */
public final class Fuels {
	private Fuels() {
	}

	/**
	 * @param type  the furnace's kind of recipes, or null for any furnace
	 * @param known the game's time for the item
	 */
	public static int burnTime(ItemStack fuel, @Nullable RecipeType<?> type, int known) {
		int own = fuel.getBurnTime(type);
		return ForgeEventFactory.getItemBurnTime(fuel, own == -1 ? known : own, type);
	}

	public static boolean isFuel(ItemStack fuel, @Nullable RecipeType<?> type) {
		Integer time = FuelRegistry.INSTANCE.get(fuel.getItem());
		return burnTime(fuel, type, time == null ? 0 : time) > 0;
	}
}
