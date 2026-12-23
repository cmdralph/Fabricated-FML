package io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.util.profiling.ProfilerFiller;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** For {@code HookedMainPass}: the game's main pass, which the generator's hooks no longer call. */
@Mixin(LevelRenderer.class)
public interface LevelRendererInvoker {
	@Invoker("addMainPass")
	void ffml$addMainPass(FrameGraphBuilder frame, FeatureRenderDispatcher.PreparedFrame features, GpuBufferSlice terrainFog,
			LevelRenderState state, ProfilerFiller profiler, ChunkSectionsToRender chunks);
}
