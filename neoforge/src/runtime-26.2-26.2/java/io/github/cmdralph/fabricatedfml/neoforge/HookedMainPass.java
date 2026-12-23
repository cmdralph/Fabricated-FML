package io.github.cmdralph.fabricatedfml.neoforge;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import io.github.cmdralph.fabricatedfml.neoforge.mixin.extensions.client.LevelRendererInvoker;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.util.profiling.ProfilerFiller;
import org.joml.Matrix4fc;

/** Where hooks.rules sends NeoForge's main pass of 26.2: Fabric API's events are in the game's. */
public final class HookedMainPass {
	private HookedMainPass() {
	}

	public static void addMainPass(LevelRenderer renderer, FrameGraphBuilder frame, FeatureRenderDispatcher.PreparedFrame features,
			GpuBufferSlice terrainFog, LevelRenderState state, ProfilerFiller profiler, ChunkSectionsToRender chunks, Matrix4fc modelView) {
		((LevelRendererInvoker) renderer).ffml$addMainPass(frame, features, terrainFog, state, profiler, chunks);
	}
}
