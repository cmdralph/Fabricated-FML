package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import io.github.cmdralph.fabricatedfml.neoforge.FenceGates;

@Mixin(BlockBehaviour.Properties.class)
abstract class BlockPropertiesMixin implements FenceGates.Sounds {
	@Unique
	private boolean ffml$kept;

	@Override
	public void ffml$keepSounds(boolean keep) {
		ffml$kept = keep;
	}

	@Override
	public boolean ffml$keepsSounds() {
		return ffml$kept;
	}
}
