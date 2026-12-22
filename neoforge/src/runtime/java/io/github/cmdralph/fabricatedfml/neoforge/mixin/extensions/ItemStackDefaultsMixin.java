package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import java.util.Objects;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

/** Fabric API and NeoForge both let an item say what crafting leaves of a stack, by methods that differ in their parameter. */
@Mixin(ItemStack.class)
abstract class ItemStackDefaultsMixin {
	/** Both of the item's methods give the item's fixed remainder unless a mod overrides them, so the one that differs counts. */
	public @Nullable ItemStackTemplate getCraftingRemainder() {
		ItemStack self = (ItemStack) (Object) this;
		Item item = self.getItem();
		ItemStackTemplate fabric = item.getCraftingRemainder(self);
		return Objects.equals(fabric, item.getCraftingRemainder()) ? item.getCraftingRemainder((ItemInstance) self) : fabric;
	}
}
