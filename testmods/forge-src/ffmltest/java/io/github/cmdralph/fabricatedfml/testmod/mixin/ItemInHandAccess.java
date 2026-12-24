package io.github.cmdralph.fabricatedfml.testmod.mixin;

import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ItemInHandRenderer.class)
public interface ItemInHandAccess {
	@Accessor("mainHandItem")
	ItemStack ffmltest$mainHandItem();
}
