package io.github.cmdralph.fabricatedfml.neoforge.mixin.lifecycle;

import net.minecraft.world.level.block.PoweredRailBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PoweredRailBlock.class)
interface PoweredRailBlockAccess {
	@Mutable
	@Accessor("isActivator")
	void ffml$setActivator(boolean activator);
}
