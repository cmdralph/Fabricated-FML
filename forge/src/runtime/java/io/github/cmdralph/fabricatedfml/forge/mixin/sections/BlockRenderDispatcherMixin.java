package io.github.cmdralph.fabricatedfml.forge.mixin.sections;

import io.github.cmdralph.fabricatedfml.forge.ForgeBlockDrawing;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;

/** Says that the block renderer has Forge's methods, which Forge's added ones are. */
@Mixin(BlockRenderDispatcher.class)
abstract class BlockRenderDispatcherMixin implements ForgeBlockDrawing {
}
