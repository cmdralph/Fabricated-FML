package io.github.cmdralph.fabricatedfml.neoforge.mixin.menu;

import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.MenuConstructor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SimpleMenuProvider.class)
public interface SimpleMenuProviderAccess {
	@Accessor("menuConstructor")
	MenuConstructor ffml$menuConstructor();
}
