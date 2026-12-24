package io.github.cmdralph.fabricatedfml.forge.mixin.sections;

import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/** The game's table of the layer of each block. */
@Mixin(ItemBlockRenderTypes.class)
public interface BlockLayersAccess {
	@Accessor("TYPE_BY_BLOCK")
	static Map<Block, RenderType> ffml$byBlock() {
		throw new AssertionError();
	}
}
