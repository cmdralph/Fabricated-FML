package io.github.cmdralph.fabricatedfml.forge.mixin.itemstack;

import com.google.common.collect.Multimap;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.ForgeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Forge's event for a stack's attribute modifiers, after Fabric API's callback, and for those its tag names too. */
@Mixin(value = ItemStack.class, priority = 1100)
abstract class ItemStackMixin {
	@ModifyReturnValue(method = "getAttributeModifiers(Lnet/minecraft/world/entity/EquipmentSlot;)Lcom/google/common/collect/Multimap;",
			at = @At("RETURN"))
	private Multimap<Attribute, AttributeModifier> ffml$event(Multimap<Attribute, AttributeModifier> found, EquipmentSlot slot) {
		return ForgeHooks.getAttributeModifiers((ItemStack) (Object) this, slot, found);
	}
}
