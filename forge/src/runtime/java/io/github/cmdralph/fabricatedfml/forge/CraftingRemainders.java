package io.github.cmdralph.fabricatedfml.forge;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Forge and Fabric API both let an item say what crafting leaves of a stack. Both give the item's fixed remainder unless a
 * mod overrides them, so Forge's answer counts where it differs from that and the game's, with Fabric API's, everywhere else.
 */
public final class CraftingRemainders {
	private CraftingRemainders() {
	}

	/** What Forge's item leaves of the stack, maybe nothing, or null where it says what every item says by itself. */
	public static @Nullable ItemStack ofForge(ItemStack stack) {
		ItemStack left = of(stack);
		Item item = stack.getItem();
		boolean usual = item.hasCraftingRemainingItem()
				? left.is(item.getCraftingRemainingItem()) && left.getCount() == 1 && !left.hasTag()
				: left.isEmpty();
		return usual ? null : left;
	}

	/** What Forge has crafting leave of the stack, maybe nothing. */
	public static ItemStack of(ItemStack stack) {
		return stack.hasCraftingRemainingItem() ? stack.getCraftingRemainingItem() : ItemStack.EMPTY;
	}
}
