package io.github.cmdralph.fabricatedfml.forge;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.fabricmc.fabric.api.registry.FuelRegistry;
import net.fabricmc.fabric.impl.content.registry.FuelRegistryImpl;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.event.ForgeEventFactory;
import org.jetbrains.annotations.Nullable;

/** Forge's two steps to a fuel's time, with the value the game and Fabric API have where Forge takes it from its own table. */
public final class Fuels {
	private static final Integer NONE = -1;

	/** What was found by item, from any thread. */
	private static volatile Map<Item, Integer> kept = new ConcurrentHashMap<>();

	private Fuels() {
	}

	/**
	 * How long an item burns as Fabric API is asked, which has no stack and no furnace. Its mods may ask every tick, so an
	 * answer is kept until {@link #forget}.
	 *
	 * @param known the time Fabric API has for the item
	 * @return null if it isn't a fuel
	 */
	public static @Nullable Integer burnTime(Item item, @Nullable Integer known) {
		Map<Item, Integer> times = kept;
		Integer time = times.get(item);
		if (time == null) {
			int burns = burnTime(item.getDefaultInstance(), null, known == null ? 0 : known);
			time = known == null && burns == 0 ? NONE : (Integer) burns;
			times.put(item, time);
		}
		return time.equals(NONE) ? null : time;
	}

	/** An answer that is being looked for meanwhile goes with the others. */
	public static void forget() {
		kept = new ConcurrentHashMap<>();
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
		// What Fabric API answers for an item has been here already (FuelRegistryImplMixin).
		int time = ((FuelRegistryImpl) FuelRegistry.INSTANCE).getFuelTimes().getOrDefault(fuel.getItem(), 0);
		return burnTime(fuel, type, time) > 0;
	}
}
