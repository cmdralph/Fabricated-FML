package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.FenceGateBlock;
import org.spongepowered.asm.mixin.Mixin;

/** NeoForge's hooks of the constructors fill these; the generator can't give them a first value. */
@Mixin(FenceGateBlock.class)
abstract class FenceGateBlockMixin {
	public SoundEvent openSound;
	public SoundEvent closeSound;
}
