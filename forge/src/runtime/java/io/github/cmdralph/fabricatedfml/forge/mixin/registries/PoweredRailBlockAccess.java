package io.github.cmdralph.fabricatedfml.forge.mixin.registries;

import net.minecraft.world.level.block.PoweredRailBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PoweredRailBlock.class)
interface PoweredRailBlockAccess {
	@Mutable
	@Accessor(value = "isActivator", remap = false)
	void ffml$setActivator(boolean activator);
}
