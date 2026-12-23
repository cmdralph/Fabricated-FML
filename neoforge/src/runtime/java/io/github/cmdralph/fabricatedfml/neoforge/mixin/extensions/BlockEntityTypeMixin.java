package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions;

import net.minecraft.world.level.block.entity.BlockEntityType;
import org.spongepowered.asm.mixin.Mixin;

/** NeoForge's hooks of the constructors fill it; the generator can't give it a first value. */
@Mixin(BlockEntityType.class)
abstract class BlockEntityTypeMixin {
	public boolean onlyOpCanSetNbt;
}
