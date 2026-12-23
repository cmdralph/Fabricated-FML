package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.world.level.block.PoweredRailBlock;
import org.spongepowered.asm.mixin.Mixin;

/** NeoForge's hooks of the constructors fill it; the generator can't give it a first value. */
@Mixin(PoweredRailBlock.class)
abstract class PoweredRailBlockMixin {
	public boolean isActivator;
}
