package io.github.cmdralph.fabricatedfml.forge.mixin.itemstack;

import com.google.common.collect.Multimap;
import net.fabricmc.fabric.api.item.v1.FabricItem;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/**
 * The game's stacks ask their item by Fabric API's methods, so those ask Forge's, which by themselves give the game's
 * answers. A Fabric mod's item overrides Fabric API's method and never comes here.
 */
@Mixin(Item.class)
abstract class ItemMixin implements FabricItem {
	@Override
	public Multimap<Attribute, AttributeModifier> getAttributeModifiers(ItemStack stack, EquipmentSlot slot) {
		return ((Item) (Object) this).getAttributeModifiers(slot, stack);
	}

	@Override
	public boolean isSuitableFor(ItemStack stack, BlockState state) {
		return ((Item) (Object) this).isCorrectToolForDrops(stack, state);
	}
}
