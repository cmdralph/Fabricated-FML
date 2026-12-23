package io.github.cmdralph.fabricatedfml.neoforge;

import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.List;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent.AdditionalSectionRenderer;

/**
 * NeoForge builds a section through an overload that takes the renderers mods add to it. Fabric API hooks the game's
 * method, so that has to build the section, and our mixin in it reads the renderers from here.
 */
public final class SectionHooks {
	private static final ThreadLocal<List<AdditionalSectionRenderer>> RENDERERS = new ThreadLocal<>();

	private SectionHooks() {
	}

	/** In place of NeoForge's call of its overload, from the task that builds a section. */
	public static SectionCompiler.Results compile(SectionCompiler compiler, SectionPos pos, RenderSectionRegion region,
			VertexSorting sorting, SectionBufferBuilderPack builders, List<AdditionalSectionRenderer> renderers) {
		if (renderers.isEmpty()) return compiler.compile(pos, region, sorting, builders);
		RENDERERS.set(renderers);
		try {
			return compiler.compile(pos, region, sorting, builders);
		} finally {
			RENDERERS.set(null);
		}
	}

	/** The renderers of the section this thread is building. */
	public static List<AdditionalSectionRenderer> renderers() {
		List<AdditionalSectionRenderer> renderers = RENDERERS.get();
		return renderers == null ? List.of() : renderers;
	}
}
