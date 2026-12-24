package io.github.cmdralph.fabricatedfml.forge.mixin.sections;

import net.minecraft.core.BlockPos;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The method Forge adds to a chunk's compile task, whose class can't be named from here. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.ChunkRenderDispatcher$RenderChunk$ChunkCompileTask")
public interface CompileTaskAccess {
	@Invoker(value = "getModelData", remap = false)
	ModelData ffml$modelData(BlockPos pos);
}
