package io.github.cmdralph.fabricatedfml.neoforge.written;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.resources.Identifier;

abstract class OitPipelineSetBuilderConstructor extends OitPipelineSet.Builder {
	public OitPipelineSetBuilderConstructor(RenderPipeline.Snippet baseSnippet, Identifier locationSuffix) {
		super(baseSnippet, locationSuffix.getPath());
		this.locationSuffixId = locationSuffix;
	}
}
